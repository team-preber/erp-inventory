package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {
}
