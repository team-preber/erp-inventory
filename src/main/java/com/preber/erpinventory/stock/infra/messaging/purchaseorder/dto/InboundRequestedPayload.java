package com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto;

import java.util.List;
import java.util.Objects;

/**
 * 구매 주문 입고 명령(INBOUND_REQUESTED)의 내용. 주문의 모든 라인을 발주 수량 전량으로 받는다.
 *
 * @param purchaseOrderId 업무 키. 같은 주문은 한 번만 재고에 반영한다
 */
public record InboundRequestedPayload(Long purchaseOrderId, String orderNumber, Long warehouseId, Long actorUserId,
                                      String receiptMemo, List<InboundLinePayload> lines) {

    // 빠진 값은 다시 받아도 같으므로 변환 단계에서 막아 바로 DLT로 보낸다.
    public InboundRequestedPayload {
        Objects.requireNonNull(purchaseOrderId, "purchaseOrderId은(는) 필수입니다.");
        Objects.requireNonNull(orderNumber, "orderNumber은(는) 필수입니다.");
        Objects.requireNonNull(warehouseId, "warehouseId은(는) 필수입니다.");
        Objects.requireNonNull(actorUserId, "actorUserId은(는) 필수입니다.");
        Objects.requireNonNull(lines, "lines은(는) 필수입니다.");
    }
}
