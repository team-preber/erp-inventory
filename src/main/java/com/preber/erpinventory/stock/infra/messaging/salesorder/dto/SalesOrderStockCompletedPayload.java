package com.preber.erpinventory.stock.infra.messaging.salesorder.dto;

import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import java.time.Instant;
import java.util.List;

/**
 * OutboundCompleted, InboundCompleted 답장의 payload (Inventory -> Sales).
 *
 * @param warehouseId 재고를 바꾼 창고
 * @param appliedAt   재고 반영 시각. 이미 반영된 주문이면 처음 반영한 시각이다
 * @param movements   라인 번호 순 재고 변화
 */
public record SalesOrderStockCompletedPayload(
        Long warehouseId,
        Instant appliedAt,
        List<Movement> movements
) {

    public static SalesOrderStockCompletedPayload from(SalesOrderStockResponse response) {
        return new SalesOrderStockCompletedPayload(response.warehouseId(), response.appliedAt(),
                response.movements().stream().map(Movement::from).toList());
    }

    public record Movement(
            int lineNumber,
            Long itemId,
            long deltaQuantity,
            long previousQuantity,
            long newQuantity
    ) {

        private static Movement from(SalesOrderStockMovementResponse movement) {
            return new Movement(movement.lineNumber(), movement.itemId(), movement.deltaQuantity(),
                    movement.previousQuantity(), movement.newQuantity());
        }
    }
}
