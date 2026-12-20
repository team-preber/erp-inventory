package com.preber.erpinventory.stock.domain.fixture;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 테스트용 재고 이력을 만든다. 멱등 키는 겹치지 않게 무작위로 채운다.
 * DB에 저장할 이력은 {@link #movement}, {@link #adjustment}, {@link #fieldOutbound}로,
 * 저장하지 않는 단위 테스트용 이력은 {@link #withId}로 id와 기록 시각을 넣는다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StockMovementFixture {

    public static StockMovement movement(Stock stock, StockMovementType movementType, StockReferenceType referenceType,
                                         long deltaQuantity) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(movementType)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(stock.getCurrentQuantity())
                .referenceType(referenceType)
                .referenceNumber(referenceType.name() + "-0001")
                .reason("테스트")
                .actorUserId(1L)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
    }

    /** PO, SO 원천 주문 라인에 연결된 이력. 멱등 키 없이 원천 주문 ID로 중복을 막는다. */
    public static StockMovement orderLine(Stock stock, StockMovementType movementType, StockReferenceType referenceType,
                                          Long referenceId, int lineNumber, long deltaQuantity) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(movementType)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(stock.getCurrentQuantity())
                .referenceType(referenceType)
                .referenceId(referenceId)
                .referenceNumber("PO-2026-0001")
                .referenceLineNumber(lineNumber)
                .reason("테스트")
                .actorUserId(1L)
                .build();
    }

    public static StockMovement adjustment(Stock stock, long previousQuantity, long deltaQuantity, String reason,
                                           String memo, Long actorUserId, String idempotencyKey) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(StockMovementType.ADJUST)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(previousQuantity)
                .referenceType(StockReferenceType.MANUAL_ADJUSTMENT)
                .referenceNumber("ADJ-2026-0001")
                .reason(reason)
                .memo(memo)
                .actorUserId(actorUserId)
                .idempotencyKey(idempotencyKey)
                .build();
    }

    public static StockMovement fieldOutbound(Stock stock, long deltaQuantity, long unitPrice) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(StockMovementType.OUTBOUND)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(stock.getCurrentQuantity())
                .referenceType(StockReferenceType.FIELD_OUTBOUND)
                .referenceNumber("WO-1207-0103")
                .reason("REPAIR")
                .inputMethod(StockInputMethod.BARCODE_SCAN)
                .unitPrice(unitPrice)
                .actorUserId(1L)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
    }

    /** 작업 번호, 사유, 처리자를 정한 현장 출고 이력. */
    public static StockMovement fieldOutbound(Stock stock, String workOrderNumber, String reason, long deltaQuantity,
                                              long unitPrice, Long actorUserId) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(StockMovementType.OUTBOUND)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(stock.getCurrentQuantity())
                .referenceType(StockReferenceType.FIELD_OUTBOUND)
                .referenceNumber(workOrderNumber)
                .reason(reason)
                .inputMethod(StockInputMethod.MANUAL)
                .unitPrice(unitPrice)
                .actorUserId(actorUserId)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
    }

    /** id와 기록 시각을 넣은 단위 테스트용 이력. DB에 저장하지 않는다. */
    public static StockMovement withId(StockMovement movement, Long id, Instant createdAt) {
        ReflectionTestUtils.setField(movement, "id", id);
        ReflectionTestUtils.setField(movement, "createdAt", createdAt);
        return movement;
    }
}
