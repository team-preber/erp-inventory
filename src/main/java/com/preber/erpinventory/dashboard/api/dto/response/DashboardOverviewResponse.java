package com.preber.erpinventory.dashboard.api.dto.response;

import com.preber.erpinventory.dashboard.infra.client.procurement.dto.response.PurchaseOrderOverviewResponse;
import com.preber.erpinventory.dashboard.infra.client.sales.dto.response.SalesOrderOverviewResponse;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import io.swagger.v3.oas.annotations.media.Schema;

/** 본사 대시보드 KPI. 조회에 실패한 서비스의 값은 null이고, 0은 실제 집계값이 0일 때만 쓴다. */
@Schema(description = "본사 대시보드 KPI (조회에 실패한 서비스의 값은 null)")
public record DashboardOverviewResponse(
        @Schema(description = "전체 활성 부품 수 (재고 등록 여부와 무관)", example = "40", nullable = true)
        Long totalSkuCount,

        @Schema(description = "부족 재고 행 수 (현재고가 안전재고 미만, 안전재고가 있는 무재고 포함, 전사 활성 창고)", example = "17", nullable = true)
        Long lowStockCount,

        @Schema(description = "무재고(현재고 0) 재고 행 수 (전사 활성 창고)", example = "18", nullable = true)
        Long outOfStockCount,

        @Schema(description = "최근 7일(오늘 포함, 서울 달력 기준) 조정 이력 수", example = "0", nullable = true)
        Long recentAdjustmentCount,

        @Schema(description = "확정 대기(DRAFT) 구매 주문 수", example = "2", nullable = true)
        Long poDraftCount,

        @Schema(description = "확정(CONFIRMED) 구매 주문 수, 지연 포함", example = "4", nullable = true)
        Long poConfirmedCount,

        @Schema(description = "지연 구매 주문 수 (CONFIRMED이고 입고 예정일이 서울 기준 오늘 이전)", example = "1", nullable = true)
        Long poOverdueCount,

        @Schema(description = "승인 대기(REQUESTED) 발주 수", example = "2", nullable = true)
        Long soRequestedCount,

        @Schema(description = "도착 대기(APPROVED) 발주 수", example = "3", nullable = true)
        Long soApprovedCount,

        @Schema(description = "도착 대기이며 도착 희망일이 서울 기준 오늘 이전인 발주 수", example = "2", nullable = true)
        Long soOverdueCount
) {

    // 인자가 null이면 그 서비스 조회에 실패한 것이므로 해당 값을 모두 null로 둔다.
    public static DashboardOverviewResponse of(Long activeItemCount, StockOverviewResponse stock,
                                               PurchaseOrderOverviewResponse purchaseOrder,
                                               SalesOrderOverviewResponse salesOrder) {
        return new DashboardOverviewResponse(
                activeItemCount,
                stock == null ? null : stock.lowStockCount(),
                stock == null ? null : stock.outOfStockCount(),
                stock == null ? null : stock.recentAdjustmentCount(),
                purchaseOrder == null ? null : purchaseOrder.draftCount(),
                purchaseOrder == null ? null : purchaseOrder.confirmedCount(),
                purchaseOrder == null ? null : purchaseOrder.overdueCount(),
                salesOrder == null ? null : salesOrder.requestedCount(),
                salesOrder == null ? null : salesOrder.approvedCount(),
                salesOrder == null ? null : salesOrder.approvedOverdueCount());
    }
}
