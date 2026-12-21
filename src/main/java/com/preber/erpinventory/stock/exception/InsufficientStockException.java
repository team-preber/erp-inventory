package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;
import java.util.Locale;
import lombok.Getter;

/** 가용 재고가 부족한 출고 품목을 모두 담아 STOCK_INSUFFICIENT로 응답한다. */
@Getter
public class InsufficientStockException extends StockException {

    private static final String LINE_REASON = "가용 재고 %d개보다 많이 출고할 수 없습니다.";

    private final List<FieldErrorResponse> errors;

    public InsufficientStockException(List<FieldErrorResponse> errors) {
        super(StockErrorCode.STOCK_INSUFFICIENT);
        this.errors = List.copyOf(errors);
    }

    // 요청의 index번째(0부터) 라인이 가용 재고보다 많을 때의 오류. 현장 출고와 판매 주문 출고가 같은 형식을 쓴다.
    public static FieldErrorResponse lineError(int index, long available) {
        return new FieldErrorResponse("lines[" + index + "].quantity",
                String.format(Locale.ROOT, LINE_REASON, available));
    }
}
