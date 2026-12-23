package com.preber.erpinventory.stock.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "item_snapshots")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ItemSnapshot {

    @Id
    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "sku", length = 30)
    private String sku;

    @Column(name = "item_name", nullable = false, length = 100)
    private String itemName;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "safety_quantity", nullable = false)
    private long safetyQuantity;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;
}
