package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long>, StockMovementRepositoryCustom {

    @Query("""
            SELECT m FROM StockMovement m
            JOIN FETCH m.stock s
            JOIN FETCH s.warehouse
            WHERE m.id = :movementId
            """)
    Optional<StockMovement> findWithStockById(@Param("movementId") Long movementId);

    @Query("""
            SELECT m FROM StockMovement m
            JOIN FETCH m.stock s
            JOIN FETCH s.warehouse
            WHERE m.idempotencyKey = :idempotencyKey
            """)
    Optional<StockMovement> findWithStockByIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    // 조정 이력이 없으면 null
    @Query("""
            SELECT MAX(m.createdAt) FROM StockMovement m
            WHERE m.stock.id = :stockId
              AND m.movementType = com.preber.erpinventory.stock.domain.model.StockMovementType.ADJUST
            """)
    Instant findLastAdjustedAt(@Param("stockId") Long stockId);

    // 조정 번호(ADJ-YYYY-NNNN) 일련번호. 롤백돼도 되돌리지 않으므로 결번이 생길 수 있다.
    @Query(value = "SELECT nextval('stock_adjustment_number_seq')", nativeQuery = true)
    long nextAdjustmentNumberSequence();
}
