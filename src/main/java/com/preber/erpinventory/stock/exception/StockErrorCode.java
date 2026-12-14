package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum StockErrorCode implements ErrorCode {
    STOCK_ADJUSTMENT_MEMO_REQUIRED(HttpStatus.BAD_REQUEST, "STOCK_ADJUSTMENT_MEMO_REQUIRED", "기타 사유는 메모를 입력해 주세요."),
    STOCK_QUANTITY_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "STOCK_QUANTITY_OUT_OF_RANGE", "조정 후 재고가 0보다 작거나 허용 범위를 벗어납니다."),
    STOCK_BELOW_RESERVED(HttpStatus.CONFLICT, "STOCK_BELOW_RESERVED", "조정 후 재고가 예약 재고보다 적습니다."),
    STOCK_ADJUSTMENT_NO_CHANGE(HttpStatus.CONFLICT, "STOCK_ADJUSTMENT_NO_CHANGE", "현재 재고와 같은 수량으로는 조정할 수 없습니다."),
    STOCK_VERSION_CONFLICT(HttpStatus.CONFLICT, "STOCK_VERSION_CONFLICT", "재고가 다른 요청으로 변경되었습니다. 현재 재고를 다시 조회해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
