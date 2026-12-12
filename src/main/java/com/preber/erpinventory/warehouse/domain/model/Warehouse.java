package com.preber.erpinventory.warehouse.domain.model;

import com.preber.erpinventory.global.entity.BaseTimeEntity;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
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
        validateSupplyWarehouse(type, supplyWarehouse);
        this.code = code;
        this.name = name;
        this.type = type;
        this.supplyWarehouse = supplyWarehouse;
        this.address = address;
        this.active = true;
    }

    // 창고명, 주소, 담당 공급 창고를 바꾼다. 코드와 유형은 바꿀 수 없다.
    // supplyWarehouse가 null이면 기존 담당 공급 창고를 유지하고, 기존과 다른 창고면 새로 검증한 뒤 바꾼다.
    public void update(String name, Warehouse supplyWarehouse, String address) {
        if (supplyWarehouse != null && !isCurrentSupplyWarehouse(supplyWarehouse)) {
            validateSupplyWarehouse(type, supplyWarehouse);
            this.supplyWarehouse = supplyWarehouse;
        }
        this.name = name;
        this.address = address;
    }

    // 비활성 BRANCH를 다시 활성화할 때는 담당 공급 창고가 활성 상태여야 한다.
    public void changeActive(boolean active) {
        if (active && !this.active && type == WarehouseType.BRANCH && !supplyWarehouse.isActive()) {
            throw new WarehouseException(WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
        }
        this.active = active;
    }

    public boolean isHq() {
        return type == WarehouseType.HQ;
    }

    private boolean isCurrentSupplyWarehouse(Warehouse warehouse) {
        return this.supplyWarehouse != null && this.supplyWarehouse.getId().equals(warehouse.getId());
    }

    // HQ는 담당 공급 창고가 없어야 하고, BRANCH는 활성 HQ 창고를 지정해야 한다.
    private static void validateSupplyWarehouse(WarehouseType type, Warehouse supplyWarehouse) {
        if (type == WarehouseType.HQ) {
            if (supplyWarehouse != null) {
                throw new WarehouseException(WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
            }
            return;
        }
        if (supplyWarehouse == null || !supplyWarehouse.isHq()) {
            throw new WarehouseException(WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
        if (!supplyWarehouse.isActive()) {
            throw new WarehouseException(WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
        }
    }
}
