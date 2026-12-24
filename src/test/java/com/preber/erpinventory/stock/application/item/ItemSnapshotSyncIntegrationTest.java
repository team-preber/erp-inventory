package com.preber.erpinventory.stock.application.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotBatchRequest;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotSyncRequest;
import com.preber.erpinventory.stock.domain.model.ItemSnapshot;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class ItemSnapshotSyncIntegrationTest {

    private static final long ITEM_ID = 601L;
    private static final long SECOND_ITEM_ID = 602L;

    @Autowired
    private ItemSnapshotRepository repository;

    @Autowired
    private ItemSnapshotService service;

    @AfterEach
    void cleanUp() {
        repository.deleteAllById(List.of(ITEM_ID, SECOND_ITEM_ID));
    }

    @Test
    @DisplayName("이전 버전은 무시하고 같은 버전과 새 버전은 반영하며 역순 배치도 성공으로 처리한다")
    void ignoresOnlyOlderVersions() {
        assertThat(service.syncBatch(batch(item(ITEM_ID, "필터", 7, true, 2)))).isEqualTo(1L);
        assertThat(service.syncBatch(batch(
                item(ITEM_ID, "이전 이름", 3, false, 1),
                item(ITEM_ID, "재전송 이름", 5, false, 2),
                item(SECOND_ITEM_ID, "베어링", 5, true, 0)))).isEqualTo(3L);

        assertSnapshot(2, "재전송 이름", 5, false);

        assertThat(service.syncBatch(batch(item(ITEM_ID, "새 필터", 10, false, 3)))).isEqualTo(1L);
        assertSnapshot(3, "새 필터", 10, false);
        assertThat(repository.findAllById(List.of(ITEM_ID, SECOND_ITEM_ID))).hasSize(2);
    }

    @Test
    @DisplayName("배치 저장 중 DB 오류가 발생하면 앞서 반영한 부품도 롤백한다")
    void rollsBackWhenAnySnapshotFails() {
        ItemSnapshotBatchRequest request = batch(
                item(ITEM_ID, "필터", 7, true, 2),
                item(SECOND_ITEM_ID, "가".repeat(101), 5, true, 0));

        assertThatThrownBy(() -> service.syncBatch(request)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(repository.findAllById(List.of(ITEM_ID, SECOND_ITEM_ID))).isEmpty();
    }

    private void assertSnapshot(long version, String name, long safety, boolean active) {
        ItemSnapshot snapshot = repository.findById(ITEM_ID).orElseThrow();
        assertThat(snapshot.getSourceVersion()).isEqualTo(version);
        assertThat(snapshot.getItemName()).isEqualTo(name);
        assertThat(snapshot.getSafetyQuantity()).isEqualTo(safety);
        assertThat(snapshot.isActive()).isEqualTo(active);
    }

    private ItemSnapshotBatchRequest batch(ItemSnapshotSyncRequest... items) {
        return new ItemSnapshotBatchRequest(List.of(items));
    }

    private ItemSnapshotSyncRequest item(long id, String name, long safety, boolean active, long version) {
        return new ItemSnapshotSyncRequest(id, "SKU-" + id, name, 12L, safety, active, version);
    }
}
