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
import com.preber.erpinventory.stock.domain.repository.DailyMovementCountQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementSummaryQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockMovementSortField;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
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
public class StockMovementService {

    private static final int DEFAULT_PERIOD_DAYS = 30;
    private static final long MAX_PERIOD_DAYS = 365;

    private final StockMovementRepository stockMovementRepository;
    private final StockItemReader stockItemReader;
    private final StockActorReader stockActorReader;
    private final Clock clock;

    // 재고 이력 목록 조회 (IV-06)
    @Transactional(readOnly = true)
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

        // 부품명은 부품 스냅샷에서 가져오고 검색어도 스냅샷 부품명과 부품 코드로 찾는다.
        StockMovementSearchCondition condition = conditionOf(request, scope);
        Page<StockMovementSummaryQueryDto> movements = stockMovementRepository.search(
                condition, request.keyword(), sort, page);

        // 기록 일시로 정렬할 때만 현재 페이지에 나온 서울 날짜별 전체 건수를 한 번에 구한다. 다른 정렬은 null이다.
        Map<LocalDate, Long> dayCounts = sort.field() == StockMovementSortField.CREATED_AT
                ? stockMovementRepository.countByDays(condition, request.keyword(), movements.getContent().stream()
                        .map(movement -> dayOf(movement.createdAt())).distinct().toList()).stream()
                        .collect(Collectors.toMap(DailyMovementCountQueryDto::day, DailyMovementCountQueryDto::count))
                : Map.of();
        return PageResponse.from(movements.map(movement -> StockMovementSummaryResponse.of(
                movement, dayCounts.get(dayOf(movement.createdAt())))));
    }

    // 범위 밖 이력은 존재 여부를 드러내지 않도록 이력 없음(404)으로 응답한다.
    // Item과 User 응답을 기다리는 동안 DB 연결을 잡지 않도록 @Transactional을 붙이지 않는다. 응답에 쓰는 재고와 창고는 이력과 함께 읽는다.
    // NOT_SUPPORTED를 붙이면 트랜잭션이 없어도 조회에 쓴 연결이 메서드가 끝날 때까지 남는다.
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
    private StockMovementSearchCondition conditionOf(StockMovementSearchRequest request, StockAccessScope scope) {
        LocalDate endDate = request.endDate();
        LocalDate startDate = request.startDate();
        if (startDate == null) {
            endDate = BusinessDate.today(clock);
            startDate = endDate.minusDays(DEFAULT_PERIOD_DAYS - 1);
        }

        return new StockMovementSearchCondition(
                scope.warehouseId(),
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

    private static LocalDate dayOf(Instant instant) {
        return LocalDate.ofInstant(instant, BusinessDate.ZONE);
    }
}
