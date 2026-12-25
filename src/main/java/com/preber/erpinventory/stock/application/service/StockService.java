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
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.count.StockCountCache;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.overview.StockOverviewCache;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockOverviewQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.domain.repository.StockSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockSortField;
import com.preber.erpinventory.stock.domain.repository.StockStatusFilter;
import com.preber.erpinventory.stock.domain.repository.StockSummaryQueryDto;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 재고 목록, 현황, 부품별 상세 조회.
 * 목록과 현황은 부품 스냅샷을 조인해 DB에서 검색, 상태 계산, 정렬 및 페이지 조회를 수행한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {

    private static final int RECENT_ADJUSTMENT_DAYS = 7;
    private static final int RECENT_MOVEMENT_LIMIT = 5;

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final StockItemReader stockItemReader;
    private final WarehouseRepository warehouseRepository;
    private final StockOverviewCache stockOverviewCache;
    private final StockCountCache stockCountCache;
    private final Clock clock;

    // 재고 목록 조회 (IV-01)
    public PageResponse<StockSummaryResponse> getStocks(StockSearchRequest request, AuthenticatedUser user) {

        // 본사 역할은 전사 범위, 지점 역할은 소속 창고 범위로 조회한다.
        StockAccessScope scope = StockAccessScope.of(user);

        // 창고 필터가 있으면 요청에 포함된 모든 창고가 접근 범위 안에 있는지 확인한다.
        if (request.warehouseIds() != null) {
            request.warehouseIds().forEach(scope::validateAccess);
        }

        SortSpec<StockSortField> sort = SortParser.parse(request.sort(), StockSortField.class, StockSortField.ITEM_NAME);
        PageRequest page = PageRequestFactory.of(request.page(), request.size());
        StockStatusFilter status = request.status() == null
                ? null : StockStatusFilter.valueOf(request.status().name());

        StockSearchCondition condition = new StockSearchCondition(
                scope.warehouseId(), request.warehouseIds(), normalizedKeyword(request.keyword()), status);
        List<StockSummaryQueryDto> rows = stockRepository.search(condition, sort, page);

        return PageResponse.from(PageableExecutionUtils
                .getPage(rows, page, () -> countStocks(condition, rows.isEmpty()))
                .map(StockSummaryResponse::of));
    }

    // 범위를 벗어난 페이지는 저장된 건수가 틀렸을 수 있으므로 다시 세어 실제 마지막 페이지를 알려 준다.
    private long countStocks(StockSearchCondition condition, boolean outOfRange) {
        if (outOfRange || !condition.isUnfilteredCompanyWide()) {
            return stockRepository.countMatching(condition);
        }
        return stockCountCache.getCompanyWide(() -> stockRepository.countMatching(condition));
    }

    // 재고 현황 조회 (IV-02)
    // 목록 검색 조건과 관계없이 권한 범위의 활성 창고 재고 행으로 집계한다.
    // 최근 조정 건수는 이력 목록과 같은 결과가 나오도록 비활성 창고의 조정도 센다.
    // 전사 범위만 캐시한다. 캐시에 있을 때 DB 연결을 잡지 않도록 트랜잭션을 열지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public StockOverviewResponse getOverview(AuthenticatedUser user) {
        StockAccessScope scope = StockAccessScope.of(user);
        if (scope.isCompanyWide()) {
            return stockOverviewCache.getCompanyWide(() -> aggregateOverview(scope));
        }
        return aggregateOverview(scope);
    }

    private StockOverviewResponse aggregateOverview(StockAccessScope scope) {
        StockOverviewQueryDto overview = stockRepository.aggregateActiveWarehouseStocks(scope.warehouseId());
        return StockOverviewResponse.of(overview.totalSkuCount(), overview.lowStockCount(),
                overview.outOfStockCount(), countRecentAdjustments(scope));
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
                scope.warehouseId(), null, null, null, Set.of(StockMovementResponseType.ADJUST), from, to));
    }

    // 공백뿐인 검색어는 검색 조건이 없는 것으로 처리한다.
    private static String normalizedKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return keyword.toLowerCase(Locale.ROOT);
    }
}
