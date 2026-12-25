package com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 변환 오류(JacksonException)여야 공통 모듈이 재시도하지 않고 바로 DLT로 보낸다. */
class InboundRequestedPayloadTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"purchaseOrderId", "orderNumber", "warehouseId", "actorUserId", "lines"})
    @DisplayName("입고 명령에 필수값이 없으면 변환에 실패한다")
    void rejectsMissingField(String field) {
        ObjectNode payload = payload();
        payload.remove(field);

        assertThatThrownBy(() -> jsonMapper.treeToValue(payload, InboundRequestedPayload.class))
                .isInstanceOf(JacksonException.class)
                .hasMessageContaining(field);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"lineNumber", "itemId", "itemSku", "quantity"})
    @DisplayName("입고 명령의 라인에 필수값이 없으면 변환에 실패한다")
    void rejectsMissingLineField(String field) {
        ObjectNode payload = payload();
        ((ObjectNode) payload.path("lines").get(0)).remove(field);

        assertThatThrownBy(() -> jsonMapper.treeToValue(payload, InboundRequestedPayload.class))
                .isInstanceOf(JacksonException.class)
                .hasMessageContaining(field);
    }

    @Test
    @DisplayName("입고 메모는 없어도 된다")
    void allowsMissingMemo() {
        InboundRequestedPayload payload = jsonMapper.treeToValue(payload(), InboundRequestedPayload.class);

        assertThat(payload.receiptMemo()).isNull();
        assertThat(payload.lines()).containsExactly(new InboundLinePayload(1, 214L, "SKU-214", 10L));
    }

    private ObjectNode payload() {
        return (ObjectNode) jsonMapper.readTree("""
                {"purchaseOrderId": 501, "orderNumber": "PO-2026-0001", "warehouseId": 1, "actorUserId": 7,
                 "lines": [{"lineNumber": 1, "itemId": 214, "itemSku": "SKU-214", "quantity": 10}]}
                """);
    }
}
