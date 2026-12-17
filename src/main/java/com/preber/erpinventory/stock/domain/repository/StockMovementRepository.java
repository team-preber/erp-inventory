package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import java.time.Instant;
import java.util.List;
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

    // 구매 주문 입고 원장. 주문당 한 번 반영하므로 라인마다 최대 한 건이다.
    @Query("""
            SELECT m FROM StockMovement m
            JOIN FETCH m.stock s
            JOIN FETCH s.warehouse
            WHERE m.referenceType = PURCHASE_ORDER
              AND m.referenceId = :purchaseOrderId
              AND m.movementType = INBOUND
            ORDER BY m.referenceLineNumber
            """)
    List<StockMovement> findPurchaseReceiptMovements(@Param("purchaseOrderId") Long purchaseOrderId);

    // 같은 구매 주문의 입고 반영을 트랜잭션이 끝날 때까지 직렬화한다. 원장이 아직 없어 잠글 행이 없으므로 advisory lock을 쓴다.
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('PURCHASE_RECEIPT:' || CAST(:purchaseOrderId AS text), 0))",
            nativeQuery = true)
    Integer lockPurchaseReceipt(@Param("purchaseOrderId") Long purchaseOrderId);
}
