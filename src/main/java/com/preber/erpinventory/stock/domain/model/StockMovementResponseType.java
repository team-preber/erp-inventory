package com.preber.erpinventory.stock.domain.model;

/**
 * 화면에 보이는 재고 이동 유형. 원장의 movement_type, reference_type, delta_quantity로 계산하며 저장하지 않는다.
 * 응답뿐 아니라 이력 검색 조건과 정렬에도 같은 규칙을 쓰므로 원장 Entity와 함께 둔다.
 * 선언 순서가 유형 정렬 순서다.
 */
public enum StockMovementResponseType {
    INBOUND, OUTBOUND, FIELD_OUTBOUND, ADJUST;

    // TRANSFER는 증감 부호로 입고와 출고를 가른다. 일반 출고와 현장 출고는 원천 유형으로 가른다.
    public static StockMovementResponseType of(StockMovementType movementType, StockReferenceType referenceType,
                                               long deltaQuantity) {
        return switch (movementType) {
            case INBOUND -> INBOUND;
            case OUTBOUND -> referenceType == StockReferenceType.FIELD_OUTBOUND ? FIELD_OUTBOUND : OUTBOUND;
            case ADJUST -> ADJUST;
            case TRANSFER -> deltaQuantity > 0 ? INBOUND : OUTBOUND;
        };
    }
}
