package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;
import java.util.Locale;
import lombok.Getter;

/** 가용 재고가 부족한 출고 품목을 모두 담아 STOCK_INSUFFICIENT로 응답한다. */
@Getter
public class InsufficientStockException extends StockException {

    private static final String LINE_REASON = "가용 재고 %d개보다 많이 출고할 수 없습니다.";

    private final List<LineShortage> shortages;

    public InsufficientStockException(List<LineShortage> shortages) {
        super(StockErrorCode.STOCK_INSUFFICIENT);
        this.shortages = List.copyOf(shortages);
    }

    // API 응답의 errors. 현장 출고와 판매 주문 출고가 같은 형식을 쓴다.
    public List<FieldErrorResponse> getErrors() {
        return shortages.stream()
                .map(shortage -> new FieldErrorResponse("lines[" + shortage.lineIndex() + "].quantity",
                        String.format(Locale.ROOT, LINE_REASON, shortage.availableQuantity())))
                .toList();
    }

    // 요청의 lineIndex번째(0부터) 라인이 그때의 가용 재고보다 많다.
    public record LineShortage(int lineIndex, long availableQuantity) {
    }
}
