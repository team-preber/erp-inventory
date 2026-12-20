package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * 판매 주문 출고, 입고 재고 반영 결과. 처음 반영할 때와 재시도로 저장된 원장을 돌려줄 때 같은 값이다.
 */
@Schema(description = "판매 주문 재고 반영 결과")
public record SalesOrderStockResponse(
        @Schema(description = "판매 주문 ID", example = "31")
        Long salesOrderId,

        @Schema(description = "판매 주문 번호", example = "SO-2026-0001")
        String orderNumber,

        @Schema(description = "반영한 창고 ID", example = "1")
        Long warehouseId,

        @Schema(description = "반영 시각 (원장 기록 시각 중 가장 늦은 값)", example = "2026-12-20T01:00:00Z")
        Instant appliedAt,

        @Schema(description = "라인 번호 순 재고 변화")
        List<SalesOrderStockMovementResponse> movements
) {

    // 한 주문의 한 방향(출고 또는 입고) 원장으로 만든다. 빈 목록이 아니어야 하고, 주문 번호와 창고는 모든 라인이 같다.
    public static SalesOrderStockResponse of(Long salesOrderId, List<StockMovement> movements) {
        StockMovement first = movements.getFirst();
        Instant appliedAt = movements.stream()
                .map(StockMovement::getCreatedAt)
                .max(Comparator.naturalOrder())
                .orElseThrow();
        List<SalesOrderStockMovementResponse> lines = movements.stream()
                .sorted(Comparator.comparing(StockMovement::getReferenceLineNumber))
                .map(SalesOrderStockMovementResponse::from)
                .toList();
        return new SalesOrderStockResponse(salesOrderId, first.getReferenceNumber(),
                first.getStock().getWarehouse().getId(), appliedAt, lines);
    }
}
