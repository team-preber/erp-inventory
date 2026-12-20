package com.preber.erpinventory.stock.domain.model;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 현장 출고(FIELD_OUTBOUND) 사유. stock_movements.reason에 코드 이름으로 저장한다. */
@Getter
@RequiredArgsConstructor
public enum FieldOutboundReason {
    REPAIR("수리", false),
    REPLACEMENT("교체", false),
    INSPECTION("점검", false),
    OTHER("기타", true);

    private final String description;
    private final boolean memoRequired;

    // 메모가 필요한 사유(기타)는 공백이 아닌 메모가 있어야 한다.
    public void validateMemo(String memo) {
        if (memoRequired && (memo == null || memo.isBlank())) {
            throw new StockException(StockErrorCode.FIELD_OUTBOUND_MEMO_REQUIRED);
        }
    }
}
