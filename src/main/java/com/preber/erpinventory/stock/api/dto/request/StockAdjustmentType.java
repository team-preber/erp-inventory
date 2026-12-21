package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;

/** 재고 조정 방식. 원장에 저장하지 않고 조정 후 수량을 계산하는 데만 쓴다. */
public enum StockAdjustmentType {
    INCREASE, DECREASE, SET;

    // 증가, 감소는 재고를 실제로 바꿔야 하므로 0을 받지 않는다. 0은 SET(실측량 0)에서만 쓴다.
    public void validateQuantity(long quantity) {
        if (this != SET && quantity == 0) {
            throw new StockException(StockErrorCode.STOCK_ADJUSTMENT_QUANTITY_ZERO);
        }
    }

    // 결과가 long 범위를 넘으면 400. 음수, 예약 재고 미만 같은 결과 검증은 Stock이 한다.
    public long apply(long currentQuantity, long quantity) {
        try {
            return switch (this) {
                case INCREASE -> Math.addExact(currentQuantity, quantity);
                case DECREASE -> Math.subtractExact(currentQuantity, quantity);
                case SET -> quantity;
            };
        } catch (ArithmeticException exception) {
            throw new StockException(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
        }
    }
}
