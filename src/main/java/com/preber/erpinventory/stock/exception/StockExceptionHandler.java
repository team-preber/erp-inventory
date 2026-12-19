package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.response.ErpResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 공통 BusinessException 처리는 errors를 담지 않으므로, 품목별 사유가 필요한 재고 예외만 먼저 처리한다.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class StockExceptionHandler {

    @ExceptionHandler(InsufficientStockException.class)
    public ErpResponse<Void> handleInsufficientStock(InsufficientStockException exception) {
        log.warn("[{}] code={} errors={}", exception.getClass().getSimpleName(),
                exception.getErrorCode().getCode(), exception.getErrors());
        return ErpResponse.failure(exception.getErrorCode(), exception.getErrors());
    }
}
