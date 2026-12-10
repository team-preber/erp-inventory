package com.preber.erpinventory.stock.domain.model;

import com.preber.erpinventory.global.entity.BaseTimeEntity;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(
        name = "stocks",
        uniqueConstraints = @UniqueConstraint(
                name = "UK_STOCKS_WAREHOUSE_ITEM",
                columnNames = {"warehouse_id", "item_id"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Stock extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "item_sku", nullable = false, length = 30)
    private String itemSku;

    @Column(name = "current_quantity", nullable = false)
    private long currentQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private long reservedQuantity;

    @Version
    @Column(nullable = false)
    private Long version;

    @Builder
    private Stock(Warehouse warehouse, Long itemId, String itemSku) {
        this.warehouse = warehouse;
        this.itemId = itemId;
        this.itemSku = itemSku;
        this.currentQuantity = 0L;
        this.reservedQuantity = 0L;
    }

}
