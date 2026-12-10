package com.preber.erpinventory.warehouse.domain.model;

import com.preber.erpinventory.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "warehouses")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Warehouse extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Column(nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WarehouseType type;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supply_warehouse_id")
    private Warehouse supplyWarehouse;

    @Column(length = 200)
    private String address;

    @Column(nullable = false)
    private boolean active;

    @Builder
    private Warehouse(String code, String name, WarehouseType type, Warehouse supplyWarehouse, String address) {
        this.code = code;
        this.name = name;
        this.type = type;
        this.supplyWarehouse = supplyWarehouse;
        this.address = address;
        this.active = true;
    }
}
