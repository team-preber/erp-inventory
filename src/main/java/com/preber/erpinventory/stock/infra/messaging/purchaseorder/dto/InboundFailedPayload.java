package com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto;

/**
 * 구매 주문 입고를 거절한 결과(INBOUND_FAILED). 재고는 바뀌지 않았다.
 *
 * @param code   거절 사유의 오류 코드
 * @param reason 사용자에게 보여줄 거절 사유
 */
public record InboundFailedPayload(Long purchaseOrderId, String code, String reason) {
}
