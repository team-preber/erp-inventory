package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovementType;
import java.time.Instant;

/**
 * 본사 창고의 주문 단위 입출고 한 건. 주문의 여러 원장 행을 하나로 묶은 결과다.
 *
 * @param movementType INBOUND(PO 입고) 또는 OUTBOUND(SO 출고)
 * @param referenceId  원천 주문 ID
 * @param createdAt    그 주문 원장 행 중 가장 이른 기록 시각
 */
public record OrderMovementQueryDto(StockMovementType movementType, Long referenceId, Instant createdAt) {
}
