package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.ItemSnapshot;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ItemSnapshotRepository extends JpaRepository<ItemSnapshot, Long> {

    long countByActiveTrue();

    // 실시간 동기화와 전체 동기화가 순서 없이 와도 오래된 버전이 최신 스냅샷을 덮어쓰지 않게 버전을 비교해 저장한다.
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO item_snapshots (item_id, sku, item_name, category_id, safety_quantity,
                                        active, source_version, synced_at)
            VALUES (:itemId, :sku, :itemName, :categoryId, :safetyQuantity,
                    :active, :sourceVersion, :syncedAt)
            ON CONFLICT (item_id) DO UPDATE SET
                sku = EXCLUDED.sku,
                item_name = EXCLUDED.item_name,
                category_id = EXCLUDED.category_id,
                safety_quantity = EXCLUDED.safety_quantity,
                active = EXCLUDED.active,
                source_version = EXCLUDED.source_version,
                synced_at = EXCLUDED.synced_at
            WHERE item_snapshots.source_version <= EXCLUDED.source_version
            """, nativeQuery = true)
    int upsertUnlessOlder(@Param("itemId") long itemId, @Param("sku") String sku, @Param("itemName") String itemName,
                          @Param("categoryId") Long categoryId,
                          @Param("safetyQuantity") long safetyQuantity, @Param("active") boolean active,
                          @Param("sourceVersion") long sourceVersion, @Param("syncedAt") Instant syncedAt);
}
