package com.preber.erpinventory.stock.infra.messaging.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.kafka.producer.ErpKafkaPublisher;
import com.preber.erpcommon.testsupport.container.EnableKafkaTestContainer;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.stock.domain.model.ItemSnapshot;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.ConsumerFactory;

/** 실제 Kafka로 부품 이벤트를 받아 스냅샷에 반영되는지 검증한다. */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "erp.kafka.retry.interval-ms=100"
})
@EnablePostgresTestContainer
@EnableRedisTestContainer
@EnableKafkaTestContainer
class ItemEventListenerTest {

    private static final String TOPIC = "erp.item.events";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final AtomicLong IDS = new AtomicLong(800_000);

    @Autowired
    private ErpKafkaPublisher publisher;
    @Autowired
    private ItemSnapshotRepository repository;
    @Autowired
    private ConsumerFactory<String, byte[]> consumerFactory;

    private long itemId;

    @BeforeEach
    void setUp() {
        itemId = IDS.incrementAndGet();
    }

    @AfterEach
    void cleanUp() {
        repository.deleteById(itemId);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ItemCreated", "ItemUpdated", "ItemDeactivated", "ItemActivated"})
    @DisplayName("부품 이벤트를 받으면 전체 값과 버전을 스냅샷에 저장한다")
    void savesSnapshot(String eventType) throws Exception {
        send(eventType, 3L, payload("엔진오일 필터"));

        awaitVersion(3);
        ItemSnapshot snapshot = snapshot();
        assertThat(snapshot.getSku()).isEqualTo("SKU-" + itemId);
        assertThat(snapshot.getItemName()).isEqualTo("엔진오일 필터");
        assertThat(snapshot.getCategoryId()).isEqualTo(12L);
        assertThat(snapshot.getSafetyQuantity()).isEqualTo(10);
        assertThat(snapshot.isActive()).isFalse();
    }

    @Test
    @DisplayName("이전 버전의 이벤트가 늦게 도착하면 최신 스냅샷을 유지한다")
    void ignoresOlderVersion() throws Exception {
        send("ItemUpdated", 4L, payload("새 이름"));
        send("ItemUpdated", 3L, payload("옛 이름"));
        awaitConsumed();

        assertThat(snapshot().getItemName()).isEqualTo("새 이름");
        assertThat(snapshot().getSourceVersion()).isEqualTo(4);
        assertThat(deadLetterCount()).isZero();
    }

    @Test
    @DisplayName("같은 이벤트를 다시 받아도 스냅샷이 같다")
    void acceptsRedeliveredEvent() throws Exception {
        EventEnvelope<?> event = event("ItemUpdated", 3L, payload("엔진오일 필터"));
        send(event);
        send(event);
        awaitConsumed();

        assertThat(snapshot().getItemName()).isEqualTo("엔진오일 필터");
        assertThat(snapshot().getSourceVersion()).isEqualTo(3);
        assertThat(deadLetterCount()).isZero();
    }

    @Test
    @DisplayName("모르는 이벤트는 내용이 달라도 오류 없이 넘긴다")
    void ignoresUnknownEvent() throws Exception {
        send("ItemPriceChanged", 9L, Map.of("unitPrice", 1000));
        send("ItemUpdated", 1L, payload("엔진오일 필터"));

        awaitVersion(1);
        assertThat(deadLetterCount()).isZero();
    }

    @Test
    @DisplayName("필수값이 없는 이벤트는 스냅샷을 바꾸지 않고 DLT로 보낸다")
    void sendsIncompletePayloadToDeadLetterTopic() throws Exception {
        Map<String, Object> incomplete = payload("엔진오일 필터");
        incomplete.remove("safetyQuantity");

        send("ItemUpdated", 3L, incomplete);

        await().atMost(TIMEOUT).until(() -> deadLetterCount() == 1);
        assertThat(repository.findById(itemId)).isEmpty();
    }

    @Test
    @DisplayName("버전이 없는 이벤트는 스냅샷을 바꾸지 않고 DLT로 보낸다")
    void sendsEventWithoutVersionToDeadLetterTopic() throws Exception {
        send("ItemUpdated", null, payload("엔진오일 필터"));

        await().atMost(TIMEOUT).until(() -> deadLetterCount() == 1);
        assertThat(repository.findById(itemId)).isEmpty();
    }

    private Map<String, Object> payload(String name) {
        return new HashMap<>(Map.of("sku", "SKU-" + itemId, "itemName", name, "categoryId", 12,
                "safetyQuantity", 10, "active", false));
    }

    private EventEnvelope<?> event(String eventType, Long version, Object payload) {
        return EventEnvelope.event(eventType, 1, "Item", itemId, version, payload, Instant.now());
    }

    private void send(String eventType, Long version, Object payload) throws Exception {
        send(event(eventType, version, payload));
    }

    private void send(EventEnvelope<?> event) throws Exception {
        publisher.publish(TOPIC, event).get(10, TimeUnit.SECONDS);
    }

    private ItemSnapshot snapshot() {
        return repository.findById(itemId).orElseThrow();
    }

    private void awaitVersion(long version) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(repository.findById(itemId))
                .get().extracting(ItemSnapshot::getSourceVersion).isEqualTo(version));
    }

    // 리스너 그룹이 지금까지 보낸 메시지를 모두 커밋할 때까지 기다린다.
    private void awaitConsumed() {
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer("erp-inventory.item-snapshot", "check")) {
            List<TopicPartition> partitions = partitions(consumer, TOPIC);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions);
            await().pollInSameThread().atMost(TIMEOUT).until(() -> {
                var committed = consumer.committed(Map.copyOf(ends).keySet());
                return ends.entrySet().stream().allMatch(end -> end.getValue() == 0
                        || committed.get(end.getKey()) != null
                        && committed.get(end.getKey()).offset() >= end.getValue());
            });
        }
    }

    // 이 부품의 메시지 중 DLT로 간 건수
    private long deadLetterCount() {
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer("dlt-check", null)) {
            List<TopicPartition> partitions = partitions(consumer, TOPIC + "-dlt");
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> ends = consumer.endOffsets(partitions);
            long count = 0;
            while (ends.entrySet().stream().anyMatch(end -> consumer.position(end.getKey()) < end.getValue())) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (("Item:" + itemId).equals(record.key())) {
                        count++;
                    }
                }
            }
            return count;
        }
    }

    private static List<TopicPartition> partitions(Consumer<?, ?> consumer, String topic) {
        return consumer.partitionsFor(topic).stream()
                .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
    }
}
