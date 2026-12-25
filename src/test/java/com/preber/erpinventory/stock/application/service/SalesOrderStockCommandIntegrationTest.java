package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.kafka.event.MessageType;
import com.preber.erpcommon.kafka.producer.ErpKafkaPublisher;
import com.preber.erpcommon.testsupport.container.EnableKafkaTestContainer;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.messaging.salesorder.SalesOrderStockMessages;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCommandPayload;
import com.preber.erpinventory.stock.infra.messaging.salesorder.dto.SalesOrderStockCommandPayload.Line;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/**
 * Sales의 재고 명령을 받아 재고를 바꾸고 답장하는 흐름을 실제 DB와 실제 Kafka로 검증한다.
 * Sales는 명령을 직접 보내고 답장 토픽을 읽어 모아 두는 FakeSales가 대신한다.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "erp.outbox.relay.enabled=true",
        "erp.outbox.poll-interval=100ms",
        "erp.kafka.retry.interval-ms=100"
})
@EnablePostgresTestContainer
@EnableRedisTestContainer
@EnableKafkaTestContainer
class SalesOrderStockCommandIntegrationTest {

    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 주문 ID
    private static final AtomicLong IDS = new AtomicLong(700_000 + (System.nanoTime() % 100_000) * 10);
    private static final String ORDER_NUMBER = "SO-2026-0001";
    private static final long ACTOR_ID = 7L;
    private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

    @TestConfiguration
    static class KafkaTestConfig {

        // erp-infra kafka/topics.conf와 같은 토픽과 파티션 수. 브로커의 토픽 자동 생성에 기대지 않는다.
        @Bean
        NewTopic commandTopic() {
            return new NewTopic("erp.inventory.commands", 3, (short) 1);
        }

        @Bean
        NewTopic replyTopic() {
            return new NewTopic("erp.sales.replies", 3, (short) 1);
        }

        @Bean
        FakeSales fakeSales() {
            return new FakeSales();
        }
    }

    static class FakeSales {

        private final List<EventEnvelope<JsonNode>> replies = new CopyOnWriteArrayList<>();

        @KafkaListener(topics = "erp.sales.replies", groupId = "erp-sales.stock-reply")
        void onReply(EventEnvelope<JsonNode> reply) {
            replies.add(reply);
        }

        List<EventEnvelope<JsonNode>> repliesOf(long salesOrderId) {
            return replies.stream().filter(reply -> reply.aggregateId() == salesOrderId).toList();
        }
    }

    @Autowired
    private ErpKafkaPublisher erpKafkaPublisher;

    @Autowired
    private FakeSales sales;

    @MockitoSpyBean
    private SalesOrderStockService salesOrderStockService;

    @MockitoBean
    private StockItemReader stockItemReader;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> warehouseIds = new ArrayList<>();
    private Warehouse hqWarehouse;
    private Warehouse branchWarehouse;
    private long salesOrderId;
    private long firstItemId;
    private long secondItemId;

    @BeforeEach
    void setUp() {
        hqWarehouse = saveWarehouse(hq(code(), "서울 권역 창고"));
        branchWarehouse = saveWarehouse(branch(code(), "강남 지점 창고", hqWarehouse));
        salesOrderId = IDS.incrementAndGet();
        firstItemId = IDS.incrementAndGet();
        secondItemId = IDS.incrementAndGet();
        saveStock(firstItemId, 100);
        saveStock(secondItemId, 30);
    }

    @AfterEach
    void tearDown() {
        for (Long id : warehouseIds.reversed()) {
            jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
            jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
        }
    }

    @Test
    @DisplayName("출고 명령이면 재고를 빼고, 명령을 가리키는 OutboundCompleted를 답장한다")
    void shipsAndReplies() {
        EventEnvelope<SalesOrderStockCommandPayload> command = outbound(20, 10);

        send(command);

        EventEnvelope<JsonNode> reply = awaitReplies(1).getFirst();
        assertThat(reply.eventType()).isEqualTo("OutboundCompleted");
        assertThat(reply.messageType()).isEqualTo(MessageType.EVENT);
        assertThat(reply.aggregateType()).isEqualTo("SalesOrder");
        assertThat(reply.correlationId()).isEqualTo(command.correlationId());
        assertThat(reply.causationId()).isEqualTo(command.eventId());
        assertThat(reply.payload().get("warehouseId").asLong()).isEqualTo(hqWarehouse.getId());
        assertThat(Instant.parse(reply.payload().get("appliedAt").asString())).isNotNull();
        assertThat(reply.payload().get("movements").get(0).get("newQuantity").asLong()).isEqualTo(80);
        assertThat(reply.payload().get("movements").get(1).get("newQuantity").asLong()).isEqualTo(20);
        assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
        assertThat(currentQuantity(hqWarehouse, secondItemId)).isEqualTo(20);
    }

    @Test
    @DisplayName("출고한 주문의 입고 명령이면 Item을 부르지 않고 지점 재고를 만들어 InboundCompleted를 답장한다")
    void receivesWithoutItemCall() {
        send(outbound(20, 10));
        awaitReplies(1);

        send(inbound(20, 10));

        assertThat(awaitReplies(2).get(1).eventType()).isEqualTo("InboundCompleted");
        assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
        assertThat(currentQuantity(branchWarehouse, secondItemId)).isEqualTo(10);
        assertThat(jdbcTemplate.queryForObject("SELECT item_sku FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                String.class, branchWarehouse.getId(), firstItemId)).isEqualTo("SKU-" + firstItemId);
        verifyNoInteractions(stockItemReader);
    }

    @Test
    @DisplayName("한 라인이라도 부족하면 재고를 바꾸지 않고, 부족한 라인을 담은 OutboundFailed를 답장한다")
    void repliesFailedWhenInsufficient() {
        send(outbound(20, 31));

        EventEnvelope<JsonNode> reply = awaitReplies(1).getFirst();
        assertThat(reply.eventType()).isEqualTo("OutboundFailed");
        assertThat(reply.payload().get("errorCode").asString()).isEqualTo("STOCK_INSUFFICIENT");
        assertThat(reply.payload().get("lines")).singleElement().satisfies(line -> {
            assertThat(line.get("lineNumber").asInt()).isEqualTo(2);
            assertThat(line.get("itemId").asLong()).isEqualTo(secondItemId);
            assertThat(line.get("requestedQuantity").asLong()).isEqualTo(31);
            assertThat(line.get("availableQuantity").asLong()).isEqualTo(30);
        });
        assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(100);
        assertThat(movementCount()).isZero();
    }

    @Test
    @DisplayName("부족으로 거절한 주문도 재고를 채운 뒤 새 명령으로 승인하면 출고한다")
    void shipsWithNewCommandAfterRejection() {
        send(outbound(20, 31));
        awaitReplies(1);
        jdbcTemplate.update("UPDATE stocks SET current_quantity = 31 WHERE warehouse_id = ? AND item_id = ?",
                hqWarehouse.getId(), secondItemId);

        send(outbound(20, 31));

        assertThat(awaitReplies(2).get(1).eventType()).isEqualTo("OutboundCompleted");
        assertThat(currentQuantity(hqWarehouse, secondItemId)).isZero();
    }

    @Test
    @DisplayName("비활성 지점 창고면 lines 없이 InboundFailed를 답장한다")
    void repliesFailedWhenWarehouseInactive() {
        jdbcTemplate.update("UPDATE warehouses SET active = false WHERE id = ?", branchWarehouse.getId());

        send(inbound(20, 10));

        EventEnvelope<JsonNode> reply = awaitReplies(1).getFirst();
        assertThat(reply.eventType()).isEqualTo("InboundFailed");
        assertThat(reply.payload().get("errorCode").asString()).isEqualTo("STOCK_WAREHOUSE_INACTIVE");
        assertThat(reply.payload().has("lines")).isFalse();
        assertThat(movementCount()).isZero();
    }

    @Test
    @DisplayName("Sales가 같은 eventId로 다시 보내면 재고도 답장도 한 번만 만든다")
    void processesResentCommandOnce() {
        EventEnvelope<SalesOrderStockCommandPayload> command = outbound(20, 10);
        send(command);
        awaitReplies(1);

        send(command);
        // 같은 주문은 같은 파티션이라, 뒤에 보낸 명령의 답장이 오면 앞의 재전송도 처리가 끝난 것이다.
        send(inbound(20, 10));

        assertThat(awaitReplies(2)).extracting(EventEnvelope::eventType)
                .containsExactly("OutboundCompleted", "InboundCompleted");
        assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
    }

    @Test
    @DisplayName("API로 이미 출고한 주문의 명령이면 재고를 다시 빼지 않고 처음 결과로 OutboundCompleted를 답장한다")
    void repliesCompletedForAlreadyShippedOrder() {
        EventEnvelope<SalesOrderStockCommandPayload> command = outbound(20, 10);
        SalesOrderStockRequest request = command.payload().toRequest(salesOrderId);
        Instant appliedAt = salesOrderStockService.ship(request).appliedAt();

        send(command);

        EventEnvelope<JsonNode> reply = awaitReplies(1).getFirst();
        assertThat(reply.eventType()).isEqualTo("OutboundCompleted");
        assertThat(Instant.parse(reply.payload().get("appliedAt").asString()))
                .isCloseTo(appliedAt, within(1, ChronoUnit.MILLIS));
        assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
        assertThat(movementCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("일시 장애는 실패로 답장하지 않고 다시 처리해 OutboundCompleted를 답장한다")
    void retriesTemporaryFailure() {
        willThrow(new TransientDataAccessResourceException("DB 연결 끊김")).willCallRealMethod()
                .given(salesOrderStockService).ship(any());

        send(outbound(20, 10));

        assertThat(awaitReplies(1)).extracting(EventEnvelope::eventType).containsExactly("OutboundCompleted");
        assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
        verify(salesOrderStockService, times(2)).ship(any());
    }

    @Test
    @DisplayName("같은 토픽의 구매 주문 명령은 건너뛰고 뒤의 판매 주문 명령을 처리한다")
    void skipsPurchaseOrderCommand() {
        EventEnvelope<SalesOrderStockCommandPayload> command = inbound(20, 10);
        send(new EventEnvelope<>(command.eventId(), command.eventType(), 1, MessageType.COMMAND, "PurchaseOrder",
                salesOrderId, null, command.occurredAt(), command.correlationId(), null, command.payload()));

        send(outbound(20, 10));

        assertThat(awaitReplies(1)).extracting(EventEnvelope::eventType).containsExactly("OutboundCompleted");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM inbox_events WHERE event_id = ?",
                Long.class, command.eventId())).isZero();
    }

    private EventEnvelope<SalesOrderStockCommandPayload> outbound(long firstQuantity, long secondQuantity) {
        return command("OutboundRequested", hqWarehouse, null, firstQuantity, secondQuantity);
    }

    private EventEnvelope<SalesOrderStockCommandPayload> inbound(long firstQuantity, long secondQuantity) {
        return command("InboundRequested", branchWarehouse, "박스 1개 파손", firstQuantity, secondQuantity);
    }

    private EventEnvelope<SalesOrderStockCommandPayload> command(String eventType, Warehouse warehouse, String memo,
                                                                 long firstQuantity, long secondQuantity) {
        SalesOrderStockCommandPayload payload = new SalesOrderStockCommandPayload(ORDER_NUMBER, warehouse.getId(),
                ACTOR_ID, memo, List.of(new Line(1, firstItemId, firstQuantity), new Line(2, secondItemId, secondQuantity)));
        return EventEnvelope.command(eventType, 1, "SalesOrder", salesOrderId, payload, Instant.now(),
                UUID.randomUUID(), null);
    }

    private void send(EventEnvelope<?> command) {
        try {
            erpKafkaPublisher.publish(SalesOrderStockMessages.COMMAND_TOPIC, command).get(10, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("명령을 보내지 못했습니다.", exception);
        }
    }

    private List<EventEnvelope<JsonNode>> awaitReplies(int count) {
        await(() -> sales.repliesOf(salesOrderId).size() >= count);
        List<EventEnvelope<JsonNode>> replies = sales.repliesOf(salesOrderId);
        assertThat(replies).hasSize(count);
        return replies;
    }

    private static void await(BooleanSupplier condition) {
        Instant limit = Instant.now().plus(WAIT_LIMIT);
        while (!condition.getAsBoolean() && Instant.now().isBefore(limit)) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }
    }

    private static String code() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private Warehouse saveWarehouse(Warehouse warehouse) {
        Warehouse saved = warehouseRepository.save(warehouse);
        warehouseIds.add(saved.getId());
        return saved;
    }

    private void saveStock(long itemId, long quantity) {
        stockRepository.save(StockFixture.stock(hqWarehouse, itemId, "SKU-" + itemId, quantity));
    }

    private long currentQuantity(Warehouse warehouse, long itemId) {
        return jdbcTemplate.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM stock_movements WHERE reference_type = 'SALES_ORDER' AND reference_id = ?",
                Long.class, salesOrderId);
    }
}
