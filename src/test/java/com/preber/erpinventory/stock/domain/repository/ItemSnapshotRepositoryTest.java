package com.preber.erpinventory.stock.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpinventory.stock.domain.model.ItemSnapshot;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
class ItemSnapshotRepositoryTest {

    private static final long ITEM_ID = 501L;
    private static final Instant SYNCED_AT = Instant.parse("2026-12-21T00:00:01Z");

    @Autowired
    private ItemSnapshotRepository repository;

    @Test
    @DisplayName("이전 버전은 무시하고 같은 버전은 다시 덮어쓰며 새 버전은 갱신한다")
    void ignoresOnlyOlderVersions() {
        assertThat(repository.upsertUnlessOlder(ITEM_ID, null, "필터", null, 7, true, 2, SYNCED_AT)).isEqualTo(1);
        assertThat(repository.findById(ITEM_ID)).isPresent();

        assertThat(repository.upsertUnlessOlder(ITEM_ID, null, "이전 이름", null, 1, false, 1, SYNCED_AT.plusSeconds(1)))
                .isZero();
        ItemSnapshot unchanged = repository.findById(ITEM_ID).orElseThrow();
        assertThat(unchanged.getItemName()).isEqualTo("필터");
        assertThat(unchanged.getSafetyQuantity()).isEqualTo(7L);
        assertThat(unchanged.isActive()).isTrue();
        assertThat(unchanged.getSourceVersion()).isEqualTo(2L);
        assertThat(unchanged.getSyncedAt()).isEqualTo(SYNCED_AT);

        // Item 커밋이 실패해 같은 버전이 다른 값으로 다시 오면 덮어써야 원본과 맞춰진다.
        assertThat(repository.upsertUnlessOlder(ITEM_ID, null, "재전송 이름", null, 2, false, 2, SYNCED_AT.plusSeconds(2)))
                .isEqualTo(1);
        ItemSnapshot resent = repository.findById(ITEM_ID).orElseThrow();
        assertThat(resent.getItemName()).isEqualTo("재전송 이름");
        assertThat(resent.isActive()).isFalse();
        assertThat(resent.getSourceVersion()).isEqualTo(2L);

        assertThat(repository.upsertUnlessOlder(ITEM_ID, null, "새 필터", null, 10, false, 3, SYNCED_AT.plusSeconds(3)))
                .isEqualTo(1);

        ItemSnapshot updated = repository.findById(ITEM_ID).orElseThrow();
        assertThat(updated.getItemName()).isEqualTo("새 필터");
        assertThat(updated.getSafetyQuantity()).isEqualTo(10L);
        assertThat(updated.isActive()).isFalse();
        assertThat(updated.getSourceVersion()).isEqualTo(3L);
        assertThat(updated.getSyncedAt()).isEqualTo(SYNCED_AT.plusSeconds(3));
        assertThat(repository.count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("부품 코드와 분류 ID를 저장하고 새 버전이 오면 함께 갱신한다")
    void savesSkuAndCategories() {
        repository.upsertUnlessOlder(ITEM_ID, "EN-FLT-001", "필터", 12L, 7, true, 0, SYNCED_AT);
        repository.upsertUnlessOlder(ITEM_ID, "EN-FLT-002", "필터", 13L, 7, true, 1, SYNCED_AT.plusSeconds(1));

        ItemSnapshot saved = repository.findById(ITEM_ID).orElseThrow();
        assertThat(saved.getSku()).isEqualTo("EN-FLT-002");
        assertThat(saved.getCategoryId()).isEqualTo(13L);
    }

    @Test
    @DisplayName("활성 부품 수는 재고 행이 있는지에 관계없이 활성 스냅샷만 집계한다")
    void countsActiveSnapshotsWithoutStocks() {
        repository.upsertUnlessOlder(ITEM_ID, null, "필터", null, 7, true, 0, SYNCED_AT);
        repository.upsertUnlessOlder(ITEM_ID + 1, null, "베어링", null, 0, true, 0, SYNCED_AT);
        repository.upsertUnlessOlder(ITEM_ID + 2, null, "브레이크 패드", null, 15, false, 0, SYNCED_AT);

        assertThat(repository.countByActiveTrue()).isEqualTo(2L);

        repository.upsertUnlessOlder(ITEM_ID, null, "필터", null, 7, false, 1, SYNCED_AT.plusSeconds(1));

        assertThat(repository.countByActiveTrue()).isEqualTo(1L);
    }
}
