package com.preber.erpinventory.stock.infra.messaging.salesorder.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.exception.InsufficientStockException.LineShortage;
import java.util.List;

/**
 * OutboundFailed, InboundFailed 답장의 payload (Inventory -> Sales).
 * 재고를 하나도 바꾸지 않고 거절을 확정했을 때만 보낸다. Sales는 이 답장을 받으면 주문을 처리 전 상태로 되돌린다.
 *
 * @param errorCode 재고 반영 API와 같은 오류 코드
 * @param message   재고 반영 API와 같은 오류 문구
 * @param lines     가용 재고가 부족한 라인. 라인과 상관없는 거절이면 보내지 않는다
 */
public record SalesOrderStockFailedPayload(
        String errorCode,
        String message,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<Line> lines
) {

    public static SalesOrderStockFailedPayload of(BusinessException rejection, SalesOrderStockRequest request) {
        List<Line> lines = rejection instanceof InsufficientStockException insufficient
                ? insufficient.getShortages().stream().map(shortage -> Line.of(shortage, request)).toList()
                : List.of();
        return new SalesOrderStockFailedPayload(rejection.getErrorCode().getCode(),
                rejection.getErrorCode().getMessage(), lines);
    }

    public record Line(
            Integer lineNumber,
            Long itemId,
            Long requestedQuantity,
            long availableQuantity
    ) {

        private static Line of(LineShortage shortage, SalesOrderStockRequest request) {
            SalesOrderStockLineRequest line = request.lines().get(shortage.lineIndex());
            return new Line(line.lineNumber(), line.itemId(), line.quantity(), shortage.availableQuantity());
        }
    }
}
