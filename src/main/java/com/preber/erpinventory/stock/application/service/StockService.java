package com.preber.erpinventory.stock.application.service;

import com.preber.erpcommon.web.request.PageRequestFactory;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.request.CurrentStockSearchRequest;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.CurrentStockResponse;
import com.preber.erpinventory.stock.api.dto.response.ItemStockResponse;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.api.dto.response.StockQuantityInternalResponse;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.domain.repository.StockSortField;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 재고 목록, 현황, 부품별 상세 조회.
 * 부품명과 안전재고는 Item 서비스에만 있어 DB에서 검색, 정렬할 수 없으므로 권한 범위의 재고 행을 모두 읽은 뒤
 * 부품 정보를 붙여 검색, 상태 계산, 정렬을 하고 마지막에 페이지를 나눈다. 초기 데이터 규모를 전제로 한 방식
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {

    private static final int RECENT_ADJUSTMENT_DAYS = 7;
    private static final int RECENT_MOVEMENT_LIMIT = 5;
    private static final Collator KOREAN_COLLATOR = Collator.getInstance(Locale.KOREAN);
    private static final Comparator<String> TEXT_ORDER = KOREAN_COLLATOR::compare;

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final StockItemReader stockItemReader;
    private final WarehouseRepository warehouseRepository;
    private final Clock clock;

    public PageResponse<StockSummaryResponse> getStocks(StockSearchRequest request, AuthenticatedUser user) {

        // 본사 역할은 전사 범위, 지점 역할은 소속 창고 범위로 조회한다.
        StockAccessScope scope = StockAccessScope.of(user);

        // 창고 필터가 있으면 요청에 포함된 모든 창고가 접근 범위 안에 있는지 확인한다.
        if (request.warehouseIds() != null) {
            request.warehouseIds().forEach(scope::validateAccess);
        }

        SortSpec<StockSortField> sort = SortParser.parse(request.sort(), StockSortField.class, StockSortField.ITEM_NAME);
        PageRequest page = PageRequestFactory.of(request.page(), request.size());

        // 권한 범위와 요청의 창고 필터를 함께 적용해 활성 창고의 재고 행을 조회한다.
        List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(scope.warehouseId(), request.warehouseIds());

        // 부품명 검색과 재고 상태 계산에 필요한 이름과 안전재고를 조회한다.
        // 페이지를 나누기 전이므로 조회할 부품 수가 페이지 크기보다 클 수 있다.
        Map<Long, ItemResponse> items = stockItemReader.readItems(rows.stream().map(StockQueryDto::itemId).toList());
        String keyword = normalizedKeyword(request.keyword());

        // 코드나 이름으로 검색하고, 부품 정보를 붙여 계산한 재고 상태로 필터링한 뒤 정렬한다.
        List<StockSummaryResponse> stocks = rows.stream()
                .filter(row -> matchesKeyword(row.itemSku(), items.get(row.itemId()), keyword))
                .map(row -> StockSummaryResponse.of(row, items.get(row.itemId())))
                .filter(stock -> matchesStatus(stock, request.status()))
                .sorted(orderOf(sort))
                .toList();

        // 검색, 상태 필터, 정렬을 전체 결과에 적용한 뒤 요청한 페이지를 자른다.
        return PageResponse.from(pageOf(stocks, page));
    }

    // 목록 검색 조건과 관계없이 권한 범위의 활성 창고 재고 행으로 집계한다.
    // 최근 조정 건수는 이력 목록과 같은 결과가 나오도록 비활성 창고의 조정도 센다.
    public StockOverviewResponse getOverview(AuthenticatedUser user) {
        StockAccessScope scope = StockAccessScope.of(user);
        List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(scope.warehouseId(), null);
        Map<Long, ItemResponse> items = stockItemReader.readItems(rows.stream().map(StockQueryDto::itemId).toList());

        // 목록과 같은 기준으로 현재고와 안전재고를 비교해 각 행의 재고 상태를 계산한다.
        List<StockSummaryResponse> stocks = rows.stream()
                .map(row -> StockSummaryResponse.of(row, items.get(row.itemId())))
                .toList();

        // 여러 창고에 같은 부품이 있어도 활성 부품 한 종류로 센다.
        long totalSkuCount = rows.stream()
                .map(StockQueryDto::itemId)
                .distinct()
                .filter(itemId -> items.containsKey(itemId) && items.get(itemId).active())
                .count();

        // 부족과 품절은 창고별 재고 행을 각각 센다. 부족은 현재고가 안전재고 미만인 행이라 안전재고가 있는 무재고 행도 포함한다.
        long lowStockCount = stocks.stream().filter(StockService::isShortage).count();
        long outOfStockCount = stocks.stream().filter(stock -> stock.status() == StockStatus.OUT_OF_STOCK).count();

        return StockOverviewResponse.of(totalSkuCount, lowStockCount, outOfStockCount,
                countRecentAdjustments(scope));
    }

    public ItemStockResponse getItemStock(Long itemId, AuthenticatedUser user) {
        StockAccessScope scope = StockAccessScope.of(user);

        // 부품 기본 정보는 Item에서 읽고, 창고별 재고와 최근 이력은 권한 범위 안에서 조회한다.
        ItemResponse item = stockItemReader.readItem(itemId);
        List<Stock> stocks = stockRepository.findActiveWarehouseStocksOfItem(itemId, scope.warehouseId());
        List<StockMovement> movements =
                stockMovementRepository.findRecentOfItem(itemId, scope.warehouseId(), RECENT_MOVEMENT_LIMIT);

        return ItemStockResponse.of(item, stocks, movements);
    }

    // 범위 검사를 창고 존재 확인보다 먼저 해 지점 역할에게 소속 외 창고의 존재 여부를 드러내지 않는다.
    // Item을 호출하지 않으므로 부품 존재와 활성 여부는 확인하지 않는다. 재고 조정이 다시 검증한다.
    public CurrentStockResponse getCurrentStock(CurrentStockSearchRequest request, AuthenticatedUser user) {
        StockAccessScope.of(user).validateAccess(request.warehouseId());
        if (!warehouseRepository.existsById(request.warehouseId())) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }

        // 재고 행이 없으면 현재고 0과 버전 null을 반환한다.
        return stockRepository.findByWarehouse_IdAndItemId(request.warehouseId(), request.itemId())
                .map(CurrentStockResponse::from)
                .orElseGet(CurrentStockResponse::noStock);
    }

    // 내부 호출용이라 권한 범위를 보지 않는다. 창고 유형과 활성 여부도 보지 않고 존재만 확인한다.
    // 중복 ID는 처음 나온 순서로 한 번만 답한다.
    // 재고 행이 없는 부품은 0으로 답하며 행을 만들지 않는다.
    public List<StockQuantityInternalResponse> getStockQuantities(Long warehouseId, List<Long> itemIds) {
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
        LinkedHashSet<Long> distinctItemIds = new LinkedHashSet<>(itemIds);
        Map<Long, Long> quantities = stockRepository.findAllByWarehouse_IdAndItemIdIn(warehouseId, distinctItemIds)
                .stream()
                .collect(Collectors.toMap(Stock::getItemId, Stock::getCurrentQuantity));

        return distinctItemIds.stream()
                .map(itemId -> StockQuantityInternalResponse.of(itemId, quantities.getOrDefault(itemId, 0L)))
                .toList();
    }

    // 오늘 포함 최근 7개 서울 달력일. 종료 시각은 내일 00:00 미만이다.
    private long countRecentAdjustments(StockAccessScope scope) {
        LocalDate today = BusinessDate.today(clock);
        Instant from = today.minusDays(RECENT_ADJUSTMENT_DAYS - 1).atStartOfDay(BusinessDate.ZONE).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant();

        // 권한 범위와 기간에 해당하는 재고 변동 중 수동 조정만 센다.
        return stockMovementRepository.countMatching(new StockMovementSearchCondition(
                scope.warehouseId(), null, null, null, null, Set.of(StockMovementResponseType.ADJUST), from, to));
    }

    // 공백뿐인 검색어는 검색 조건이 없는 것으로 처리한다.
    private static String normalizedKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return keyword.toLowerCase(Locale.ROOT);
    }

    // 부품 코드 또는 부품명 부분 일치, 대소문자 무시. Item에서 찾지 못한 부품은 부품 코드로만 찾는다.
    private static boolean matchesKeyword(String itemSku, ItemResponse item, String keyword) {
        if (keyword == null) {
            return true;
        }
        if (itemSku.toLowerCase(Locale.ROOT).contains(keyword)) {
            return true;
        }
        return item != null && item.name().toLowerCase(Locale.ROOT).contains(keyword);
    }

    // 값이 없는 행(부품명 누락, 조정 이력 없음)은 방향과 관계없이 마지막이다.
    // 동률은 id 오름차순으로 고정하고, 최근 조정일 내림차순만 id도 내림차순이다.
    private static Comparator<StockSummaryResponse> orderOf(SortSpec<StockSortField> sort) {
        boolean ascending = sort.isAscending();

        // 문자열에는 한국어 비교 규칙을 적용하고, 수량·상태·날짜는 각 타입의 순서로 비교한다.
        Comparator<StockSummaryResponse> key = switch (sort.field()) {
            case ITEM_SKU -> keyOrder(StockSummaryResponse::itemSku, TEXT_ORDER, ascending);
            case ITEM_NAME -> keyOrder(StockSummaryResponse::itemName, TEXT_ORDER, ascending);
            case WAREHOUSE_NAME -> keyOrder(StockSummaryResponse::warehouseName, TEXT_ORDER, ascending);
            case CURRENT_QUANTITY -> keyOrder(StockSummaryResponse::currentQuantity, Comparator.naturalOrder(), ascending);
            case SAFETY_QUANTITY -> keyOrder(StockSummaryResponse::safetyQuantity, Comparator.naturalOrder(), ascending);
            case STATUS -> keyOrder(StockSummaryResponse::status, Comparator.naturalOrder(), ascending);
            case LAST_ADJUSTED_AT -> keyOrder(StockSummaryResponse::lastAdjustedAt, Comparator.naturalOrder(), ascending);
            case SHORTAGE_PRIORITY -> ascending ? shortagePriority() : shortagePriority().reversed();
        };
        Comparator<StockSummaryResponse> byId = Comparator.comparing(StockSummaryResponse::id);
        boolean idDescending = sort.field() == StockSortField.LAST_ADJUSTED_AT && !ascending;

        return key.thenComparing(idDescending ? byId.reversed() : byId);
    }

    private static <T> Comparator<StockSummaryResponse> keyOrder(Function<StockSummaryResponse, T> key,
                                                                  Comparator<T> order, boolean ascending) {
        // 값의 정렬 방향을 정한 뒤 nullsLast를 적용해 내림차순에서도 null을 마지막에 둔다.
        return Comparator.comparing(key, Comparator.nullsLast(ascending ? order : order.reversed()));
    }

    // 부족(LOW) 필터는 현재고가 안전재고 미만인 행을 돌려줘 안전재고가 있는 무재고도 포함한다. 나머지 상태는 같은 상태만 남긴다.
    private static boolean matchesStatus(StockSummaryResponse stock, StockStatus filter) {
        if (filter == null) {
            return true;
        }
        return filter == StockStatus.LOW ? isShortage(stock) : stock.status() == filter;
    }

    private static boolean isShortage(StockSummaryResponse stock) {
        return StockStatus.isShortage(stock.currentQuantity(), stock.safetyQuantity());
    }

    // 부족 우선: 상태 순서(없음, 부족, 정상, 과잉) 다음 현재고/안전재고 비율 오름차순. 안전재고 0은 비율이 없어 같은 상태의 뒤다.
    private static Comparator<StockSummaryResponse> shortagePriority() {
        return Comparator.comparing(StockSummaryResponse::status)
                .thenComparingDouble(StockService::safetyRatio);
    }

    private static double safetyRatio(StockSummaryResponse stock) {
        if (stock.safetyQuantity() == 0) {
            return Double.POSITIVE_INFINITY;
        }
        return (double) stock.currentQuantity() / stock.safetyQuantity();
    }

    // 범위 밖 페이지는 빈 content를 반환하고 전체 건수는 유지한다.
    private static <T> PageImpl<T> pageOf(List<T> content, PageRequest page) {
        // 마지막 페이지와 범위 밖 요청 모두 결과 목록의 크기 안에서 자른다.
        int from = (int) Math.min(page.getOffset(), content.size());
        int to = Math.min(from + page.getPageSize(), content.size());
        return new PageImpl<>(content.subList(from, to), page, content.size());
    }
}
