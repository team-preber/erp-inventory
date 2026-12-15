package com.preber.erpinventory.stock.domain.model;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 수동 재고 조정(ADJUST) 사유. stock_movements.reason에 코드 이름으로 저장한다. */
@Getter
@RequiredArgsConstructor
public enum StockAdjustmentReason {
    MISSING_RECEIPT("입고 누락", false),
    DAMAGE("파손", false),
    STOCKTAKE("실사 보정", false),
    RETURN("반품", false),
    OTHER("기타", true);

    private final String description;
    private final boolean memoRequired;

    // 메모가 필요한 사유(기타)는 공백이 아닌 메모가 있어야 한다.
    public void validateMemo(String memo) {
        if (memoRequired && (memo == null || memo.isBlank())) {
            throw new StockException(StockErrorCode.STOCK_ADJUSTMENT_MEMO_REQUIRED);
        }
    }
}
