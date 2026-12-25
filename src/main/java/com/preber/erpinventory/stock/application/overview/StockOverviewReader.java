package com.preber.erpinventory.stock.application.overview;

import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockOverviewQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

/**
 * 재고 현황을 집계한다. 본사 사용자에게 모두 같은 전사 현황만 짧게 캐시한다.
 */
@Component
@RequiredArgsConstructor
public class StockOverviewReader {

    public static final String CACHE_NAME = "stock-overview";
    private static final int RECENT_ADJUSTMENT_DAYS = 7;

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final Clock clock;

    @Cacheable(cacheNames = CACHE_NAME, key = "'company-wide'", condition = "#scope.companyWide")
    public StockOverviewResponse read(StockAccessScope scope) {
        StockOverviewQueryDto overview = stockRepository.aggregateActiveWarehouseStocks(scope.warehouseId());
        return StockOverviewResponse.of(overview.totalSkuCount(), overview.lowStockCount(),
                overview.outOfStockCount(), countRecentAdjustments(scope));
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
}
