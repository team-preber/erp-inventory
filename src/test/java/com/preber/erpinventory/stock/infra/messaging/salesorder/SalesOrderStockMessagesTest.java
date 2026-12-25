package com.preber.erpinventory.stock.infra.messaging.salesorder;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.exception.InsufficientStockException.LineShortage;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCommandPayload;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCompletedPayload;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockFailedPayload;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sales와 약속한 메시지 예시(contract/sales-order-stock)대로 명령을 읽고 답장을 만드는지 검증한다.
 * 예시 파일은 erp-sales에도 똑같이 있다. 바꾸면 두 곳을 함께 바꿔야 한다.
 */
class SalesOrderStockMessagesTest {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final long SALES_ORDER_ID = 101L;
    private static final String ORDER_NUMBER = "SO-2026-0001";

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "outbound-requested, OutboundRequested, COMMAND",
            "outbound-completed, OutboundCompleted, EVENT",
            "outbound-failed, OutboundFailed, EVENT",
            "inbound-requested, InboundRequested, COMMAND",
            "inbound-completed, InboundCompleted, EVENT",
            "inbound-failed, InboundFailed, EVENT"
    })
    @DisplayName("예시 메시지의 이름과 버전이 상수와 같고, 명령만 처리 대상이다")
    void examplesUseAgreedNames(String example, String eventType, String messageType) {
        JsonNode message = read(example);

        assertThat(message.get("eventType").asString()).isEqualTo(eventType);
        assertThat(message.get("messageType").asString()).isEqualTo(messageType);
        assertThat(message.get("aggregateType").asString()).isEqualTo(SalesOrderStockMessages.AGGREGATE_TYPE);
        assertThat(message.get("eventVersion").asInt()).isEqualTo(SalesOrderStockMessages.EVENT_VERSION);
        assertThat(SalesOrderStockMessages.isCommand(eventType)).isEqualTo("COMMAND".equals(messageType));
    }

    @Test
    @DisplayName("출고 명령을 재고 반영 요청으로 바꾼다. 주문 ID는 aggregateId에서 온다")
    void readsOutboundCommand() {
        assertThat(readRequest("outbound-requested")).isEqualTo(new SalesOrderStockRequest(
                SALES_ORDER_ID, ORDER_NUMBER, 1L, 10L, null, lines()));
    }

    @Test
    @DisplayName("입고 명령은 지점 창고, 도착 확인자, 도착 메모를 담는다")
    void readsInboundCommand() {
        assertThat(readRequest("inbound-requested")).isEqualTo(new SalesOrderStockRequest(
                SALES_ORDER_ID, ORDER_NUMBER, 2L, 21L, "포장 파손", lines()));
    }

    @Test
    @DisplayName("출고 완료 답장은 예시 payload와 전체가 같다")
    void writesOutboundCompletedReply() {
        SalesOrderStockResponse response = new SalesOrderStockResponse(SALES_ORDER_ID, ORDER_NUMBER, 1L,
                Instant.parse("2026-12-14T03:00:01Z"), List.of(
                        new SalesOrderStockMovementResponse(1, 100L, -3, 20, 17),
                        new SalesOrderStockMovementResponse(2, 101L, -3, 9, 6)));

        assertThat(toJson(SalesOrderStockCompletedPayload.from(response))).isEqualTo(payload("outbound-completed"));
    }

    @Test
    @DisplayName("입고 완료 답장은 예시 payload와 전체가 같다")
    void writesInboundCompletedReply() {
        SalesOrderStockResponse response = new SalesOrderStockResponse(SALES_ORDER_ID, ORDER_NUMBER, 2L,
                Instant.parse("2026-12-15T05:00:01Z"), List.of(
                        new SalesOrderStockMovementResponse(1, 100L, 3, 0, 3),
                        new SalesOrderStockMovementResponse(2, 101L, 3, 4, 7)));

        assertThat(toJson(SalesOrderStockCompletedPayload.from(response))).isEqualTo(payload("inbound-completed"));
    }

    @Test
    @DisplayName("재고 부족 답장은 부족한 라인의 요청 수량과 가용 재고를 담고, 예시 payload와 전체가 같다")
    void writesInsufficientReply() {
        InsufficientStockException rejection = new InsufficientStockException(List.of(new LineShortage(1, 1)));

        assertThat(toJson(SalesOrderStockFailedPayload.of(rejection, readRequest("outbound-requested"))))
                .isEqualTo(payload("outbound-failed"));
    }

    @Test
    @DisplayName("라인과 상관없는 거절 답장은 lines 없이 예시 payload와 전체가 같다")
    void writesFailedReplyWithoutLines() {
        StockException rejection = new StockException(StockErrorCode.STOCK_WAREHOUSE_INACTIVE);

        assertThat(toJson(SalesOrderStockFailedPayload.of(rejection, readRequest("inbound-requested"))))
                .isEqualTo(payload("inbound-failed"));
    }

    private static List<SalesOrderStockLineRequest> lines() {
        return List.of(new SalesOrderStockLineRequest(1, 100L, 3L), new SalesOrderStockLineRequest(2, 101L, 3L));
    }

    private static SalesOrderStockRequest readRequest(String example) {
        return JSON_MAPPER.treeToValue(payload(example), SalesOrderStockCommandPayload.class)
                .toRequest(read(example).get("aggregateId").asLong());
    }

    private static JsonNode toJson(Object payload) {
        return JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(payload));
    }

    private static JsonNode payload(String example) {
        return read(example).get("payload");
    }

    private static JsonNode read(String example) {
        ClassPathResource resource = new ClassPathResource("contract/sales-order-stock/" + example + ".json");
        try (InputStream in = resource.getInputStream()) {
            return JSON_MAPPER.readTree(in);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
