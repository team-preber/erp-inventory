package com.preber.erpinventory.stock.application.service;

import com.preber.erpcommon.inbox.InboxProcessor;
import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.outbox.OutboxEventWriter;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.infra.messaging.salesorder.SalesOrderStockMessages;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCommandPayload;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCompletedPayload;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockFailedPayload;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sales의 판매 주문 재고 명령을 처리하고 결과를 답장한다. 재고 반영 규칙은 API와 같은 SalesOrderStockService를 쓴다.
 * 명령 처리 기록(Inbox), 재고와 원장, 답장(Outbox)을 한 트랜잭션에 저장하므로 재고만 바뀌고 답장이 없는 상태는 생기지 않는다.
 * Sales는 답장이 늦으면 같은 eventId로 다시 보내므로, 이미 처리한 명령은 Inbox에서 걸러 재고도 답장도 다시 만들지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SalesOrderStockCommandService {

    private final SalesOrderStockService salesOrderStockService;
    private final InboxProcessor inboxProcessor;
    private final OutboxEventWriter outboxEventWriter;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // 업무 거절(BusinessException)만 실패로 답장한다. 이 경로는 다른 서비스를 부르지 않아 업무 거절이 모두 확정된 결과다.
    // DB 오류나 재고 버전 충돌은 그대로 던져 다시 처리한다. 실패로 답장하면 Sales가 주문을 되돌리기 때문이다.
    public void handle(EventEnvelope<JsonNode> command) {
        SalesOrderStockCommandPayload payload =
                jsonMapper.treeToValue(command.payload(), SalesOrderStockCommandPayload.class);
        SalesOrderStockRequest request = payload.toRequest(command.aggregateId());

        inboxProcessor.process(SalesOrderStockMessages.COMMAND_CONSUMER, command,
                () -> applyAndReply(command, request),
                BusinessException.class,
                rejection -> replyFailed(command, request, rejection));
    }

    private void applyAndReply(EventEnvelope<JsonNode> command, SalesOrderStockRequest request) {
        switch (command.eventType()) {
            case SalesOrderStockMessages.OUTBOUND_REQUESTED -> replyCompleted(command,
                    SalesOrderStockMessages.OUTBOUND_COMPLETED, salesOrderStockService.ship(request));
            case SalesOrderStockMessages.INBOUND_REQUESTED -> replyCompleted(command,
                    SalesOrderStockMessages.INBOUND_COMPLETED, salesOrderStockService.receiveShipped(request));
            default -> throw new IllegalStateException("알 수 없는 판매 주문 재고 명령입니다: " + command.eventType());
        }
    }

    private void replyCompleted(EventEnvelope<JsonNode> command, String eventType, SalesOrderStockResponse response) {
        reply(command, eventType, SalesOrderStockCompletedPayload.from(response));
    }

    // 재고 변경은 이미 롤백됐고, 새 트랜잭션에서 실패 답장만 저장한다.
    private void replyFailed(EventEnvelope<JsonNode> command, SalesOrderStockRequest request,
                             BusinessException rejection) {
        log.info("판매 주문 재고 명령을 거절했습니다. salesOrderId={}, eventType={}, errorCode={}",
                command.aggregateId(), command.eventType(), rejection.getErrorCode().getCode());
        String eventType = SalesOrderStockMessages.OUTBOUND_REQUESTED.equals(command.eventType())
                ? SalesOrderStockMessages.OUTBOUND_FAILED
                : SalesOrderStockMessages.INBOUND_FAILED;
        reply(command, eventType, SalesOrderStockFailedPayload.of(rejection, request));
    }

    private void reply(EventEnvelope<JsonNode> command, String eventType, Object payload) {
        outboxEventWriter.write(SalesOrderStockMessages.REPLY_TOPIC, EventEnvelope.replyTo(
                command, eventType, SalesOrderStockMessages.EVENT_VERSION, payload, clock.instant()));
    }
}
