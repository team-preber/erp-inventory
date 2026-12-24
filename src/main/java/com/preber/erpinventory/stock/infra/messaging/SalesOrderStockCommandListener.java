package com.preber.erpinventory.stock.infra.messaging;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpinventory.stock.application.service.SalesOrderStockCommandService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Sales의 판매 주문 재고 명령을 받는다. 처리에 실패하면 공통 설정대로 재시도한 뒤 erp.inventory.commands-dlt로 보낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "erp.inventory.stock-saga.enabled", havingValue = "true")
public class SalesOrderStockCommandListener {

    private final SalesOrderStockCommandService salesOrderStockCommandService;

    // 구매 주문 명령도 같은 토픽으로 들어오므로 payload는 JsonNode로 받고, 처리할 명령인지 확인한 뒤 변환한다.
    @KafkaListener(topics = SalesOrderStockMessages.COMMAND_TOPIC, groupId = SalesOrderStockMessages.COMMAND_CONSUMER)
    void onCommand(EventEnvelope<JsonNode> command) {
        if (!SalesOrderStockMessages.AGGREGATE_TYPE.equals(command.aggregateType())) {
            return;
        }
        if (!SalesOrderStockMessages.isCommand(command.eventType())) {
            log.warn("처리하지 않는 판매 주문 재고 명령을 건너뜁니다. eventId={}, eventType={}",
                    command.eventId(), command.eventType());
            return;
        }
        salesOrderStockCommandService.handle(command);
    }
}
