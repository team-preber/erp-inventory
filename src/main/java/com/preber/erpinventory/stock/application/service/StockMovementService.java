package com.preber.erpinventory.stock.application.service;

import com.preber.erpcommon.web.request.PageRequestFactory;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.request.StockMovementSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.StockMovementSummaryResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.repository.StockItemSkuQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockMovementSortField;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 재고 이력 목록과 상세 조회. 이력은 수정, 삭제하지 않으며 비활성 창고와 부품의 이력도 조회한다.
 * 부품명은 Item 서비스에만 있으므로 검색어와 부품명 정렬은 권한 범위의 부품 목록을 Item에서 읽어 처리한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockMovementService {

    private static final int DEFAULT_PERIOD_DAYS = 30;
    private static final long MAX_PERIOD_DAYS = 365;
    private static final Collator KOREAN_COLLATOR = Collator.getInstance(Locale.KOREAN);

    private final StockMovementRepository stockMovementRepository;
    private final StockRepository stockRepository;
    private final StockItemReader stockItemReader;
    private final StockActorReader stockActorReader;
    private final Clock clock;

    public PageResponse<StockMovementSummaryResponse> getMovements(StockMovementSearchRequest request,
                                                                   AuthenticatedUser user) {
        validatePeriod(request.startDate(), request.endDate());

        // 본사 역할은 전사, 지점 역할은 인증 정보에 있는 소속 창고를 기준으로 조회
        StockAccessScope scope = StockAccessScope.of(user);

        // 창고 유형 필터는 전사 조회 권한에서만 사용할 수 있다.
        if (!scope.isCompanyWide() && request.warehouseType() != null) {
            throw new StockException(StockErrorCode.WAREHOUSE_TYPE_FILTER_NOT_ALLOWED);
        }

        // 창고를 명시하면 해당 창고가 사용자의 조회 범위에 있는지 확인한다.
        if (request.warehouseId() != null) {
            scope.validateAccess(request.warehouseId());
        }

        SortSpec<StockMovementSortField> sort = sortOf(request.sort());
        PageRequest page = PageRequestFactory.of(request.page(), request.size());

        String keyword = request.keyword();
        boolean itemNameSort = sort.field() == StockMovementSortField.ITEM_NAME;
        List<StockItemSkuQueryDto> scopeSkus = List.of();
        Map<Long, ItemResponse> scopeItems = Map.of();
        if (keyword != null || itemNameSort) {
            scopeSkus = stockRepository.findItemSkus(scope.warehouseId());
            scopeItems = stockItemReader.readItems(scopeSkus.stream().map(StockItemSkuQueryDto::itemId).toList());
        }

        // 부품명 정렬 or 키워드 검색이 존재하는 경우 -> item 전체 조회
        // 존재하지 않는 경우 -> 목록에 해당하는 item만 일부 조회

        // 검색어 - 검색어가 없으면 null로 필터를 생략한다.
        List<Long> keywordItemIds = null;
        if (keyword != null) {
            keywordItemIds = matchingItemIds(scopeSkus, scopeItems, keyword);

            // 일치 부품이 0 개면 바로 빈 페이지 반환한다.
            if (keywordItemIds.isEmpty()) {
                return PageResponse.from(new PageImpl<>(List.of(), page, 0));
            }
        }

        // 부품명 정렬 - 부품명 정렬에 필요한 순위를 저장소에 넘겨 DB에서 정렬한 뒤 페이지를 자른다.
        StockMovementSearchCondition condition = conditionOf(request, scope, keywordItemIds);
        Map<Long, Integer> itemNameOrder = itemNameSort ? itemNameOrderOf(scopeItems) : Map.of();
        Page<StockMovement> movements = stockMovementRepository.search(condition, sort, itemNameOrder, page);

        Map<Long, ItemResponse> items = itemsOf(movements.getContent(), scopeItems);

        // 기록 일시로 정렬할 때만 필터가 적용된 서울 날짜별 전체 건수를 구한다.
        Map<LocalDate, Long> dayCounts = Map.of();
        if (sort.field() == StockMovementSortField.CREATED_AT) {
            dayCounts = countByDay(movements.getContent(), condition);
        }

        // Item에서 찾지 못한 부품의 이름과 집계를 하지 않은 정렬의 일별 건수는 null로 내려간다.
        Map<LocalDate, Long> dayCountsByDate = dayCounts;

        return PageResponse.from(movements.map(movement -> {
            ItemResponse item = items.get(movement.getStock().getItemId());
            return StockMovementSummaryResponse.of(movement, item == null ? null : item.name(),
                    dayCountsByDate.get(dayOf(movement.getCreatedAt())));
        }));
    }

    // 범위 밖 이력은 존재 여부를 드러내지 않도록 이력 없음(404)으로 응답한다.
    public StockMovementResponse getMovement(Long movementId, AuthenticatedUser user) {
        StockAccessScope scope = StockAccessScope.of(user);
        StockMovement movement = stockMovementRepository.findWithStockById(movementId)
                .filter(found -> scope.canAccess(found.getStock().getWarehouse().getId()))
                .orElseThrow(() -> new StockException(StockErrorCode.STOCK_MOVEMENT_NOT_FOUND));
        Long itemId = movement.getStock().getItemId();
        ItemResponse item = stockItemReader.readItems(List.of(itemId)).get(itemId);
        UserResponse actor = stockActorReader.readActor(movement.getActorUserId());
        return StockMovementResponse.of(movement, item, actor, !user.branchStaff());
    }

    // 정렬을 생략하면 기록 시각 내림차순이다.
    private static SortSpec<StockMovementSortField> sortOf(String sort) {
        if (sort == null || sort.isBlank()) {
            return new SortSpec<>(StockMovementSortField.CREATED_AT, Sort.Direction.DESC);
        }
        return SortParser.parse(sort, StockMovementSortField.class, StockMovementSortField.CREATED_AT);
    }

    // 기간을 생략하면 오늘 포함 최근 30일. 서울 날짜의 시작일 00:00 이상, 종료일 다음 날 00:00 미만이다.
    private StockMovementSearchCondition conditionOf(StockMovementSearchRequest request,
                                                     StockAccessScope scope,
                                                     List<Long> keywordItemIds) {
        LocalDate endDate = request.endDate();
        LocalDate startDate = request.startDate();
        if (startDate == null) {
            endDate = BusinessDate.today(clock);
            startDate = endDate.minusDays(DEFAULT_PERIOD_DAYS - 1);
        }

        return new StockMovementSearchCondition(
                scope.warehouseId(),
                keywordItemIds,
                request.itemId(),
                request.warehouseId(),
                request.warehouseType(),
                movementTypesOf(request.movementTypes()),
                startDate.atStartOfDay(BusinessDate.ZONE).toInstant(),
                endDate.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant());
    }

    // 시작일과 종료일은 함께 지정하고, 종료일이 시작일보다 앞서지 않으며, 양 끝을 포함해 최대 365일이다.
    private static void validatePeriod(LocalDate startDate, LocalDate endDate) {
        if ((startDate == null) != (endDate == null)) {
            throw new StockException(StockErrorCode.STOCK_MOVEMENT_PERIOD_INCOMPLETE);
        }
        if (startDate == null) {
            return;
        }
        if (endDate.isBefore(startDate)) {
            throw new StockException(StockErrorCode.STOCK_MOVEMENT_PERIOD_REVERSED);
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_PERIOD_DAYS) {
            throw new StockException(StockErrorCode.STOCK_MOVEMENT_PERIOD_TOO_LONG);
        }
    }

    private static Set<StockMovementResponseType> movementTypesOf(List<StockMovementResponseType> movementTypes) {
        if (movementTypes == null || movementTypes.isEmpty()) {
            return null;
        }
        return EnumSet.copyOf(movementTypes);
    }

    // 검색어나 부품명 정렬로 범위 안 부품을 이미 읽었으면 그대로 쓰고, 아니면 현재 페이지의 부품만 읽는다.
    private Map<Long, ItemResponse> itemsOf(List<StockMovement> movements, Map<Long, ItemResponse> scopeItems) {
        if (!scopeItems.isEmpty()) {
            return scopeItems;
        }
        return stockItemReader.readItems(movements.stream()
                .map(movement -> movement.getStock().getItemId())
                .toList());
    }

    // 부품 코드 또는 부품명 부분 일치, 대소문자 무시.
    // 부품 코드는 재고에 저장된 값으로 비교해, Item에서 찾지 못한 부품도 부품 코드로 찾는다.
    private static List<Long> matchingItemIds(List<StockItemSkuQueryDto> skus, Map<Long, ItemResponse> items,
                                              String keyword) {
        String lowercaseKeyword = keyword.toLowerCase(Locale.ROOT);
        return skus.stream()
                .filter(sku -> containsIgnoreCase(sku.itemSku(), lowercaseKeyword)
                        || containsIgnoreCase(nameOf(items.get(sku.itemId())), lowercaseKeyword))
                .map(StockItemSkuQueryDto::itemId)
                .toList();
    }

    private static boolean containsIgnoreCase(String text, String lowercaseKeyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowercaseKeyword);
    }

    private static String nameOf(ItemResponse item) {
        return item == null ? null : item.name();
    }

    // 같은 이름에는 같은 순위를 부여해 이력 ID로 동률을 정렬할 수 있게 한다.
    private static Map<Long, Integer> itemNameOrderOf(Map<Long, ItemResponse> items) {
        Comparator<ItemResponse> byName = Comparator.comparing(ItemResponse::name, KOREAN_COLLATOR::compare);
        List<ItemResponse> sorted = items.values().stream()
                .sorted(byName)
                .toList();
        Map<Long, Integer> order = new HashMap<>();
        int rank = 0;
        for (int index = 0; index < sorted.size(); index++) {
            ItemResponse item = sorted.get(index);
            if (index > 0 && byName.compare(sorted.get(index - 1), item) != 0) {
                rank++;
            }
            order.put(item.id(), rank);
        }
        return order;
    }

    // 현재 페이지에 나온 서울 날짜마다 같은 검색 조건의 그날 전체 건수를 센다. 페이지를 넘겨도 같은 값이다.
    private Map<LocalDate, Long> countByDay(List<StockMovement> movements, StockMovementSearchCondition condition) {
        Map<LocalDate, Long> counts = new HashMap<>();
        for (StockMovement movement : movements) {
            LocalDate day = dayOf(movement.getCreatedAt());
            counts.computeIfAbsent(day, key -> stockMovementRepository.countMatching(condition.withCreatedPeriod(
                    key.atStartOfDay(BusinessDate.ZONE).toInstant(),
                    key.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant())));
        }
        return counts;
    }

    private static LocalDate dayOf(Instant instant) {
        return LocalDate.ofInstant(instant, BusinessDate.ZONE);
    }
}
