package com.preber.erpinventory.stock.infra.messaging.purchaseorder;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.kafka.producer.ErpKafkaPublisher;
import com.preber.erpcommon.testsupport.container.EnableKafkaTestContainer;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundLinePayload;
import com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto.InboundRequestedPayload;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.exc.ValueInstantiationException;

/** 실제 Kafka로 입고 명령을 받아 재고, 원장, 결과 메시지가 함께 저장되는지 검증한다. */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "erp.outbox.relay.enabled=true",
        "erp.outbox.poll-interval=100ms",
        "erp.kafka.retry.interval-ms=100"
})
@EnablePostgresTestContainer
@EnableKafkaTestContainer
@EnableRedisTestContainer
class PurchaseOrderInboundListenerTest {

    private static final String COMMANDS = "erp.inventory.commands";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final AtomicLong IDS = new AtomicLong(900_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private ErpKafkaPublisher publisher;
    @Autowired
    private StockRepository stockRepository;
    @Autowired
    private WarehouseRepository warehouseRepository;
    @Autowired
    private ConsumerFactory<String, byte[]> consumerFactory;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoBean
    private StockItemReader stockItemReader;

    private Warehouse warehouse;
    private long orderId;
    private long existingItemId;
    private long newItemId;

    @BeforeEach
    void setUp() {
        warehouse = warehouseRepository.save(
                hq("T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), "서울 창고"));
        orderId = IDS.incrementAndGet();
        existingItemId = IDS.incrementAndGet();
        newItemId = IDS.incrementAndGet();
        stockRepository.save(StockFixture.stock(warehouse, existingItemId, "SKU-" + existingItemId, 12));
    }

    @Test
    @DisplayName("입고 명령을 받으면 재고와 원장에 반영하고 완료 결과를 Procurement 답장 토픽으로 보낸다")
    void receivesPurchaseOrder() throws Exception {
        EventEnvelope<InboundRequestedPayload> command = command(7L, "전량 입고");

        send(command);
        awaitReplies(command.correlationId(), 1);

        assertThat(quantityOf(existingItemId)).isEqualTo(212);
        assertThat(quantityOf(newItemId)).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT item_sku FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                String.class, warehouse.getId(), newItemId)).isEqualTo("SKU-" + newItemId);
        assertThat(movementCount()).isEqualTo(2);
        Map<String, Object> reply = replies(command.correlationId()).getFirst();
        assertThat(reply).containsEntry("event_type", "InboundCompleted")
                .containsEntry("topic", "erp.procurement.replies")
                .containsEntry("aggregate_type", "PurchaseOrder")
                .containsEntry("aggregate_id", orderId)
                .containsEntry("causation_id", command.eventId());
        // 전달할 사용자 토큰이 없으므로 Item을 부르지 않는다.
        verifyNoInteractions(stockItemReader);
    }

    @Test
    @DisplayName("같은 명령이 다시 전달되면 재고를 늘리지 않고 결과도 다시 보내지 않는다")
    void ignoresRedeliveredCommand() throws Exception {
        EventEnvelope<InboundRequestedPayload> command = command(7L, "전량 입고");
        send(command);
        awaitReplies(command.correlationId(), 1);

        send(command);
        sendAndAwaitNextCommand();

        assertThat(quantityOf(existingItemId)).isEqualTo(212);
        assertThat(replies(command.correlationId())).hasSize(1);
    }

    @Test
    @DisplayName("Procurement가 새 메시지로 다시 보내면 재고는 한 번만 늘고 완료 결과를 다시 보낸다")
    void repliesAgainToResentCommand() throws Exception {
        EventEnvelope<InboundRequestedPayload> first = command(7L, "전량 입고");
        send(first);
        awaitReplies(first.correlationId(), 1);

        EventEnvelope<InboundRequestedPayload> resent = EventEnvelope.command("InboundRequested", 1,
                "PurchaseOrder", orderId, first.payload(), Instant.now(), first.correlationId(), null);
        send(resent);
        awaitReplies(first.correlationId(), 2);

        assertThat(quantityOf(existingItemId)).isEqualTo(212);
        assertThat(movementCount()).isEqualTo(2);
        assertThat(replies(first.correlationId())).extracting(reply -> reply.get("event_type"))
                .containsOnly("InboundCompleted");
    }

    @Test
    @DisplayName("비활성 창고면 재고를 바꾸지 않고 사유와 함께 거절 결과를 보낸다")
    void rejectsInactiveWarehouse() throws Exception {
        jdbc.update("UPDATE warehouses SET active = FALSE WHERE id = ?", warehouse.getId());
        EventEnvelope<InboundRequestedPayload> command = command(7L, null);

        send(command);
        awaitReplies(command.correlationId(), 1);

        assertThat(quantityOf(existingItemId)).isEqualTo(12);
        assertThat(movementCount()).isZero();
        Map<String, Object> reply = replies(command.correlationId()).getFirst();
        assertThat(reply).containsEntry("event_type", "InboundFailed")
                .containsEntry("code", "STOCK_WAREHOUSE_INACTIVE")
                .containsEntry("reason", "비활성 창고의 재고는 변경할 수 없습니다.");
    }

    @ParameterizedTest(name = "{2}")
    @CsvSource({
            "'', 1, 구매 주문 번호는 필수입니다.",
            "PO-2026-0001, 0, 라인 번호는 양수여야 합니다."
    })
    @DisplayName("값이 잘못된 명령은 재고를 바꾸지 않고 DLT 대신 거절 결과를 보낸다")
    void rejectsInvalidValues(String orderNumber, int lineNumber, String reason) throws Exception {
        InboundRequestedPayload payload = new InboundRequestedPayload(orderId, orderNumber, warehouse.getId(), 7L, null,
                List.of(new InboundLinePayload(lineNumber, existingItemId, "SKU-" + existingItemId, 200L)));
        EventEnvelope<InboundRequestedPayload> command = EventEnvelope.command("InboundRequested", 1, "PurchaseOrder",
                orderId, payload, Instant.now(), UUID.randomUUID(), null);

        send(command);
        awaitReplies(command.correlationId(), 1);

        assertThat(quantityOf(existingItemId)).isEqualTo(12);
        assertThat(movementCount()).isZero();
        assertThat(replies(command.correlationId()).getFirst()).containsEntry("event_type", "InboundFailed")
                .containsEntry("code", "INVALID_INPUT_VALUE")
                .containsEntry("reason", reason);
    }

    @Test
    @DisplayName("판매 주문의 입고 명령은 내용이 달라도 DLT로 보내지 않고 넘긴다")
    void ignoresSalesOrderCommand() throws Exception {
        EventEnvelope<Map<String, Object>> salesOrder = EventEnvelope.command("InboundRequested", 1, "SalesOrder",
                orderId, Map.of("lines", "형식이 다른 값"), Instant.now(), UUID.randomUUID(), null);

        awaitConsumed(publisher.publish(COMMANDS, salesOrder).get(10, TimeUnit.SECONDS).getRecordMetadata());

        assertThat(deadLetterKeys()).doesNotContain("SalesOrder:" + orderId);
        assertThat(replies(salesOrder.correlationId())).isEmpty();
        assertThat(quantityOf(existingItemId)).isEqualTo(12);
    }

    @Test
    @DisplayName("필수값이 없는 명령은 재고를 바꾸지 않고 변환 오류로 DLT에 보낸다")
    void sendsIncompleteCommandToDeadLetterTopic() throws Exception {
        EventEnvelope<Map<String, Object>> incomplete = EventEnvelope.command("InboundRequested", 1, "PurchaseOrder",
                orderId, Map.of("purchaseOrderId", orderId), Instant.now(), UUID.randomUUID(), null);

        send(incomplete);
        sendAndAwaitNextCommand();

        assertThat(deadLetterCause()).isEqualTo(ValueInstantiationException.class.getName());
        assertThat(quantityOf(existingItemId)).isEqualTo(12);
        assertThat(replies(incomplete.correlationId())).isEmpty();
    }

    private EventEnvelope<InboundRequestedPayload> command(Long actorUserId, String memo) {
        InboundRequestedPayload payload = new InboundRequestedPayload(orderId, "PO-2026-0001", warehouse.getId(),
                actorUserId, memo, List.of(
                new InboundLinePayload(1, existingItemId, "SKU-" + existingItemId, 200L),
                new InboundLinePayload(2, newItemId, "SKU-" + newItemId, 50L)));
        return EventEnvelope.command("InboundRequested", 1, "PurchaseOrder", orderId, payload, Instant.now(),
                UUID.randomUUID(), null);
    }

    private void send(EventEnvelope<?> envelope) throws Exception {
        publisher.publish(COMMANDS, envelope).get(10, TimeUnit.SECONDS);
    }

    // 키가 같으면 같은 파티션이라, 뒤에 보낸 명령이 처리됐으면 앞의 명령도 처리가 끝난 것이다.
    private void sendAndAwaitNextCommand() throws Exception {
        InboundRequestedPayload payload = new InboundRequestedPayload(IDS.incrementAndGet(), "PO-2026-0002", -1L, 7L,
                null, List.of(new InboundLinePayload(1, existingItemId, "SKU", 1L)));
        EventEnvelope<InboundRequestedPayload> next = EventEnvelope.command("InboundRequested", 1, "PurchaseOrder",
                orderId, payload, Instant.now(), UUID.randomUUID(), null);
        send(next);
        awaitReplies(next.correlationId(), 1);
    }

    // 판매 주문은 키가 달라 다른 파티션에 들어갈 수 있으므로, 리스너가 커밋한 위치로 처리가 끝났는지 확인한다.
    private void awaitConsumed(RecordMetadata sent) {
        TopicPartition partition = new TopicPartition(sent.topic(), sent.partition());
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer(
                PurchaseOrderInboundListener.CONSUMER, null)) {
            await().pollInSameThread().atMost(TIMEOUT).until(() -> {
                OffsetAndMetadata committed = consumer.committed(Set.of(partition)).get(partition);
                return committed != null && committed.offset() > sent.offset();
            });
        }
    }

    private Set<String> deadLetterKeys() {
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer("dlt-keys", null)) {
            List<TopicPartition> partitions = consumer.partitionsFor(COMMANDS + "-dlt").stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
            // DLT로 간 메시지가 하나도 없으면 토픽이 아직 없다.
            if (partitions.isEmpty()) {
                return Set.of();
            }
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions);
            Set<String> keys = new HashSet<>();
            await().pollInSameThread().atMost(TIMEOUT).until(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> keys.add(record.key()));
                return partitions.stream().allMatch(partition -> consumer.position(partition) >= ends.get(partition));
            });
            return keys;
        }
    }

    // 이 주문의 메시지가 DLT로 간 원인 예외
    private String deadLetterCause() {
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer("dlt-check", null)) {
            List<TopicPartition> partitions = consumer.partitionsFor(COMMANDS + "-dlt").stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            return await().pollInSameThread().atMost(TIMEOUT).until(() -> {
                for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                    if (("PurchaseOrder:" + orderId).equals(record.key())) {
                        return new String(record.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN).value(),
                                StandardCharsets.UTF_8);
                    }
                }
                return null;
            }, Objects::nonNull);
        }
    }

    private void awaitReplies(UUID sagaId, int count) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(replies(sagaId)).hasSize(count)
                .allSatisfy(reply -> assertThat(reply).containsEntry("status", "PUBLISHED")));
    }

    private List<Map<String, Object>> replies(UUID sagaId) {
        return jdbc.queryForList("""
                SELECT topic, event_type, aggregate_type, aggregate_id, causation_id, status,
                       payload ->> 'code' AS code, payload ->> 'reason' AS reason
                FROM outbox_events WHERE correlation_id = ? ORDER BY id
                """, sagaId);
    }

    private long quantityOf(long itemId) {
        return jdbc.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long movementCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM stock_movements WHERE reference_id = ? AND reference_type = 'PURCHASE_ORDER'",
                Long.class, orderId);
    }
}
