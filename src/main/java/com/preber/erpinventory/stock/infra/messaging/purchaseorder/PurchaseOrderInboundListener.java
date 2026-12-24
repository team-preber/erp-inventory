package com.preber.erpinventory.stock.infra.messaging.purchaseorder;

import com.preber.erpcommon.inbox.InboxProcessor;
import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.outbox.OutboxEventWriter;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptLineRequest;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.service.PurchaseReceiptService;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundCompletedPayload;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundFailedPayload;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundLinePayload;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundRequestedPayload;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 구매 주문 입고 명령을 재고에 반영하고 결과를 Procurement에 돌려준다.
 * 명령 토픽에는 판매 주문의 명령도 들어오므로 구매 주문의 입고 명령만 처리한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PurchaseOrderInboundListener {

    static final String CONSUMER = "erp-inventory.purchase-order-inbound";
    static final String COMMAND_TOPIC = "erp.inventory.commands";
    static final String REPLY_TOPIC = "erp.procurement.replies";
    static final String AGGREGATE_TYPE = "PurchaseOrder";
    static final String INBOUND_REQUESTED = "InboundRequested";
    static final String INBOUND_COMPLETED = "InboundCompleted";
    static final String INBOUND_FAILED = "InboundFailed";

    private final InboxProcessor inbox;
    private final OutboxEventWriter outbox;
    private final PurchaseReceiptService purchaseReceiptService;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final Clock clock;

    // 명령마다 payload 모양이 다르므로 거른 뒤에 변환한다.
    @KafkaListener(topics = COMMAND_TOPIC, groupId = CONSUMER)
    public void onCommand(EventEnvelope<JsonNode> command) {
        if (!AGGREGATE_TYPE.equals(command.aggregateType()) || !INBOUND_REQUESTED.equals(command.eventType())) {
            return;
        }
        InboundRequestedPayload payload = jsonMapper.treeToValue(command.payload(), InboundRequestedPayload.class);

        // 이 경로는 다른 서비스를 부르지 않아 업무 예외가 모두 다시 시도해도 같은 거절이다. DB 장애 등은 Kafka가 재시도한다.
        inbox.process(CONSUMER, command, () -> receive(command, payload),
                BusinessException.class, rejection -> reject(command, payload, rejection.getErrorCode().getCode(),
                        rejection.getMessage()));
    }

    private void receive(EventEnvelope<?> command, InboundRequestedPayload payload) {
        PurchaseReceiptRequest request = toRequest(payload);
        // API의 @Valid와 같은 검사다. DLT로 보내면 결과가 가지 않아 Procurement가 같은 명령을 계속 보내므로 거절로 답한다.
        String invalidReason = findInvalidReason(request);
        if (invalidReason != null) {
            reject(command, payload, CommonErrorCode.INVALID_INPUT_VALUE.getCode(), invalidReason);
            return;
        }
        PurchaseReceiptResponse receipt = purchaseReceiptService.applyInCurrentTransaction(request, itemSkusOf(payload));
        outbox.write(REPLY_TOPIC, EventEnvelope.replyTo(command, INBOUND_COMPLETED, 1,
                new InboundCompletedPayload(payload.purchaseOrderId(), receipt.appliedAt()), clock.instant()));
    }

    // 값이 모두 올바르면 null
    private String findInvalidReason(PurchaseReceiptRequest request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getMessage)
                .sorted()
                .findFirst()
                .orElse(null);
    }

    private void reject(EventEnvelope<?> command, InboundRequestedPayload payload, String code, String reason) {
        log.warn("구매 주문 입고를 거절했습니다. purchaseOrderId={}, code={}", payload.purchaseOrderId(), code);
        outbox.write(REPLY_TOPIC, EventEnvelope.replyTo(command, INBOUND_FAILED, 1,
                new InboundFailedPayload(payload.purchaseOrderId(), code, reason), clock.instant()));
    }

    private static PurchaseReceiptRequest toRequest(InboundRequestedPayload payload) {
        List<PurchaseReceiptLineRequest> lines = payload.lines().stream()
                .map(line -> new PurchaseReceiptLineRequest(line.lineNumber(), line.itemId(), line.quantity()))
                .toList();
        return new PurchaseReceiptRequest(payload.purchaseOrderId(), payload.orderNumber(), payload.warehouseId(),
                payload.actorUserId(), payload.receiptMemo(), lines);
    }

    // 부품이 중복된 명령은 PurchaseReceiptService가 거절하므로 여기서는 먼저 온 값을 쓴다.
    private static Map<Long, String> itemSkusOf(InboundRequestedPayload payload) {
        return payload.lines().stream()
                .collect(Collectors.toMap(InboundLinePayload::itemId, InboundLinePayload::itemSku,
                        (first, second) -> first));
    }
}
