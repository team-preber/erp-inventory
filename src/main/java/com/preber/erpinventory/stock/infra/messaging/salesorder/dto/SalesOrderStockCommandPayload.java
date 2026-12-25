package com.preber.erpinventory.stock.infra.messaging.salesorder.dto;

import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import java.util.List;

/**
 * OutboundRequested, InboundRequested 명령의 payload (Sales -> Inventory).
 * 판매 주문 ID는 메시지 공통 형식의 aggregateId에 있어 payload에는 없다.
 *
 * @param warehouseId 재고를 바꿀 창고. 출고는 출고 창고, 입고는 지점 창고
 * @param actorUserId 처리 사용자. 출고는 승인자, 입고는 도착 확인자
 * @param memo        입고는 도착 메모, 출고는 null
 */
public record SalesOrderStockCommandPayload(
        String orderNumber,
        Long warehouseId,
        Long actorUserId,
        String memo,
        List<Line> lines
) {

    // 재고 반영 API와 같은 요청으로 바꿔 같은 규칙으로 처리한다.
    public SalesOrderStockRequest toRequest(Long salesOrderId) {
        List<SalesOrderStockLineRequest> lineRequests = lines.stream()
                .map(line -> new SalesOrderStockLineRequest(line.lineNumber(), line.itemId(), line.quantity()))
                .toList();
        return new SalesOrderStockRequest(salesOrderId, orderNumber, warehouseId, actorUserId, memo, lineRequests);
    }

    public record Line(
            Integer lineNumber,
            Long itemId,
            Long quantity
    ) {
    }
}
