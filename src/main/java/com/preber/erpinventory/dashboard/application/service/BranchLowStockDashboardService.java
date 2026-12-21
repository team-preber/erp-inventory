package com.preber.erpinventory.dashboard.application.service;

import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import com.preber.erpinventory.dashboard.api.dto.response.BranchLowStockDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.LowStockItemResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.repository.ItemOutboundQuantityQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 지점 대시보드의 부족 재고 카드. 지점 사용자의 소속 창고(활성 창고만) 재고 행 중 부족 재고만 보여 준다.
 * 부족 기준은 재고 목록(IV-01)의 부족 필터, 재고 현황(IV-02)과 같은 StockStatus.isShortage(현재고가 안전재고 미만)다.
 * 안전재고는 Item 서비스에만 있어 재고 목록과 같은 경로로 재고 행 전체의 부품을 읽고,
 * 상태 계산과 부족 우선 정렬도 재고 목록과 같은 StockSummaryResponse 계산을 그대로 쓴다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchLowStockDashboardService {

    private static final Comparator<StockSummaryResponse> ORDER =
            StockSummaryResponse.shortagePriority().thenComparing(StockSummaryResponse::id);

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final StockItemReader stockItemReader;
    private final Clock clock;

    public BranchLowStockDashboardResponse getLowStocks(AuthenticatedUser user) {
        // 지점 역할인데 소속 창고 ID가 없으면 StockAccessScope가 BRANCH_WAREHOUSE_NOT_FOUND(404)로 막는다.
        Long warehouseId = StockAccessScope.of(user).warehouseId();

        // 비활성 창고면 재고 행이 없어 빈 결과다. 재고 행이 없는 부품은 세지 않는다.
        List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(warehouseId, null);
        Map<Long, ItemResponse> items = stockItemReader.readItems(rows.stream().map(StockQueryDto::itemId).toList());

        // 안전재고가 있는 무재고는 부족에 들고, 안전재고 0인 행은 현재고와 관계없이 부족이 아니다.
        // Item에서 찾지 못한 부품은 재고 목록과 같이 안전재고 0으로 보므로 들어오지 않는다.
        List<StockSummaryResponse> lowStocks = rows.stream()
                .map(row -> StockSummaryResponse.of(row, items.get(row.itemId())))
                .filter(stock -> StockStatus.isShortage(stock.currentQuantity(), stock.safetyQuantity()))
                .sorted(ORDER)
                .toList();

        // 무재고 수는 부족 재고 중 현재고 0인 행이라 lowStockCount의 일부다.
        long outOfStockCount = lowStocks.stream()
                .filter(stock -> stock.status() == StockStatus.OUT_OF_STOCK)
                .count();
        Map<Long, Long> outboundQuantities = lowStocks.isEmpty() ? Map.of() : last7DaysOutboundQuantities(warehouseId);

        return new BranchLowStockDashboardResponse(lowStocks.size(), outOfStockCount, lowStocks.stream()
                .map(stock -> LowStockItemResponse.of(stock, unitOf(items.get(stock.itemId())),
                        outboundQuantities.getOrDefault(stock.itemId(), 0L)))
                .toList());
    }

    // 오늘 포함 최근 7일(서울)의 부품별 현장 출고 수량. 시작일 00:00 이상, 오늘 다음 날 00:00 미만이다.
    private Map<Long, Long> last7DaysOutboundQuantities(Long warehouseId) {
        LocalDate today = BusinessDate.today(clock);
        LocalDate startDate = DashboardPeriod.LAST_7_DAYS.startDate(today);
        return stockMovementRepository.sumFieldOutboundQuantitiesByItem(warehouseId,
                        startDate.atStartOfDay(BusinessDate.ZONE).toInstant(),
                        today.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant())
                .stream()
                .collect(Collectors.toMap(ItemOutboundQuantityQueryDto::itemId, ItemOutboundQuantityQueryDto::quantity));
    }

    private static String unitOf(ItemResponse item) {
        return item == null ? null : item.unit();
    }
}
