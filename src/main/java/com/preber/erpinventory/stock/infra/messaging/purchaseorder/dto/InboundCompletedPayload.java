package com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto;

import java.time.Instant;

/** 구매 주문 입고를 재고에 반영한 결과(INBOUND_COMPLETED). */
public record InboundCompletedPayload(Long purchaseOrderId, Instant appliedAt) {
}
