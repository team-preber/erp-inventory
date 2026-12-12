package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long>, WarehouseRepositoryCustom {

    // 권역 창고를 담당 공급 창고로 참조하는 지점 창고 수. 활성, 비활성을 모두 센다.
    long countBySupplyWarehouse_Id(Long supplyWarehouseId);

    boolean existsBySupplyWarehouse_IdAndActiveTrue(Long supplyWarehouseId);

    long countByTypeAndActiveTrue(WarehouseType type);

    // 시퀀스 번호는 트랜잭션이 롤백돼도 되돌리지 않으므로 코드에 빈 번호가 생길 수 있다.
    @Query(value = "SELECT nextval('warehouse_hq_code_seq')", nativeQuery = true)
    long nextHqCodeSequence();

    @Query(value = "SELECT nextval('warehouse_branch_code_seq')", nativeQuery = true)
    long nextBranchCodeSequence();
}
