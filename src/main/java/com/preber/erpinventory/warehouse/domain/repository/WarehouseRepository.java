package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long>, WarehouseRepositoryCustom {

    // 쓰기 락(PostgreSQL에서는 SELECT ... FOR NO KEY UPDATE). 같은 창고를 바꾸는 요청을 순서대로 실행한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Warehouse w WHERE w.id = :warehouseId")
    Optional<Warehouse> findByIdForUpdate(@Param("warehouseId") Long warehouseId);

    // 공유 락(SELECT ... FOR SHARE). 공급 HQ로 검증한 뒤 커밋할 때까지 그 HQ의 상태 변경을 막는다.
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT w FROM Warehouse w WHERE w.id = :warehouseId")
    Optional<Warehouse> findByIdForShare(@Param("warehouseId") Long warehouseId);

    // 유형이 같은 창고 전체에 id 순서로 쓰기 락을 건다. 순서를 고정해 교착 상태를 막는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Warehouse w WHERE w.type = :type ORDER BY w.id")
    List<Warehouse> findAllByTypeForUpdate(@Param("type") WarehouseType type);

    @Query("SELECT w.type FROM Warehouse w WHERE w.id = :warehouseId")
    Optional<WarehouseType> findTypeById(@Param("warehouseId") Long warehouseId);

    // 권역 창고를 담당 공급 창고로 참조하는 지점 창고 수. 활성, 비활성을 모두 센다.
    long countBySupplyWarehouse_Id(Long supplyWarehouseId);

    boolean existsBySupplyWarehouse_IdAndActiveTrue(Long supplyWarehouseId);

    // 시퀀스 번호는 트랜잭션이 롤백돼도 되돌리지 않으므로 코드에 빈 번호가 생길 수 있다.
    @Query(value = "SELECT nextval('warehouse_hq_code_seq')", nativeQuery = true)
    long nextHqCodeSequence();

    @Query(value = "SELECT nextval('warehouse_branch_code_seq')", nativeQuery = true)
    long nextBranchCodeSequence();
}
