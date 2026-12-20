package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;
import lombok.Getter;

/** 가용 재고가 부족한 출고 품목을 모두 담아 STOCK_INSUFFICIENT로 응답한다. */
@Getter
public class InsufficientStockException extends StockException {

    private final List<FieldErrorResponse> errors;

    public InsufficientStockException(List<FieldErrorResponse> errors) {
        super(StockErrorCode.STOCK_INSUFFICIENT);
        this.errors = List.copyOf(errors);
    }
}
