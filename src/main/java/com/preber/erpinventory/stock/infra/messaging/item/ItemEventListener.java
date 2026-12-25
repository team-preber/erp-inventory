package com.preber.erpinventory.stock.infra.messaging.item;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotBatchRequest;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotSyncRequest;
import com.preber.erpinventory.stock.application.item.ItemSnapshotService;
import com.preber.erpinventory.stock.infra.messaging.item.dto.ItemEventPayload;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 부품 이벤트를 스냅샷에 반영한다.
 * 이벤트에 전체 값과 버전이 있어 중복되거나 순서가 바뀌어도 결과가 같으므로 Inbox를 쓰지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ItemEventListener {

    // 배포한 뒤 바꾸면 토픽에 남은 이벤트를 처음부터 다시 읽는다.
    static final String CONSUMER = "erp-inventory.item-snapshot";
    static final String TOPIC = "erp.item.events";
    private static final Set<String> SNAPSHOT_EVENTS =
            Set.of("ItemCreated", "ItemUpdated", "ItemDeactivated", "ItemActivated");

    private final ItemSnapshotService itemSnapshotService;
    private final JsonMapper jsonMapper;

    // 이벤트마다 payload 모양이 다를 수 있으므로 거른 뒤에 변환한다.
    @KafkaListener(topics = TOPIC, groupId = CONSUMER)
    public void onItemEvent(EventEnvelope<JsonNode> event) {
        if (!SNAPSHOT_EVENTS.contains(event.eventType())) {
            return;
        }
        long version = Objects.requireNonNull(event.aggregateVersion(), "부품 이벤트에는 aggregateVersion이 필수입니다.");
        ItemEventPayload payload = jsonMapper.treeToValue(event.payload(), ItemEventPayload.class);

        itemSnapshotService.syncBatch(new ItemSnapshotBatchRequest(List.of(new ItemSnapshotSyncRequest(
                event.aggregateId(), payload.sku(), payload.itemName(), payload.categoryId(),
                payload.safetyQuantity(), payload.active(), version))));
    }
}
