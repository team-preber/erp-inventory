package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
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
              AND m.movementType = ADJUST
            """)
    Instant findLastAdjustedAt(@Param("stockId") Long stockId);

    // 활성 본사 창고의 PO 입고, SO 출고를 주문 단위로 묶는다. JPQL에는 시간대 변환이 없어 서울 날짜별 집계는 호출하는 쪽이 한다.
    // 라인마다 저장 시각이 조금씩 달라 기간 시작 전에 첫 라인이 있는 주문은 기간 안 라인이 있어도 뺀다.
    @Query("""
            SELECT m.movementType, m.referenceId, MIN(m.createdAt) FROM StockMovement m
            JOIN m.stock s
            JOIN s.warehouse w
            WHERE w.type = HQ
              AND w.active = true
              AND m.referenceId IS NOT NULL
              AND ((m.movementType = INBOUND AND m.referenceType = PURCHASE_ORDER)
                OR (m.movementType = OUTBOUND AND m.referenceType = SALES_ORDER))
              AND m.createdAt >= :from
              AND m.createdAt < :to
              AND NOT EXISTS (
                  SELECT 1 FROM StockMovement e
                  WHERE e.referenceType = m.referenceType
                    AND e.referenceId = m.referenceId
                    AND e.movementType = m.movementType
                    AND e.createdAt < :from)
            GROUP BY m.movementType, m.referenceId
            """)
    List<OrderMovementQueryDto> findHqOrderMovements(@Param("from") Instant from, @Param("to") Instant to);

    // 조정 번호(ADJ-YYYY-NNNN) 일련번호. 롤백돼도 되돌리지 않으므로 결번이 생길 수 있다.
    @Query(value = "SELECT nextval('stock_adjustment_number_seq')", nativeQuery = true)
    long nextAdjustmentNumberSequence();

    // 현장 출고 작업 번호(WO-YYYY-NNNN) 일련번호. 롤백돼도 되돌리지 않으므로 결번이 생길 수 있다.
    @Query(value = "SELECT nextval('field_outbound_number_seq')", nativeQuery = true)
    long nextFieldOutboundNumberSequence();

    boolean existsByIdempotencyKey(String idempotencyKey);

    // 멱등 키가 패턴에 맞는 현장 출고 원장. 패턴은 접두어의 LIKE 특수 문자(%, _, !)를 '!'로 이스케이프하고 끝에 %를 붙인다.
    @Query("""
            SELECT m FROM StockMovement m
            JOIN FETCH m.stock s
            JOIN FETCH s.warehouse
            WHERE m.referenceType = FIELD_OUTBOUND
              AND m.idempotencyKey LIKE :keyPattern ESCAPE '!'
            """)
    List<StockMovement> findFieldOutboundMovementsByKeyPrefix(@Param("keyPattern") String keyPattern);

    // 같은 사용자의 같은 멱등 키 요청을 트랜잭션이 끝날 때까지 직렬화한다. 처음 요청은 원장이 없어 잠글 행이 없으므로 advisory lock을 쓴다.
    @Query(value = """
            SELECT 1 FROM pg_advisory_xact_lock(
                hashtextextended('FIELD_OUTBOUND:' || CAST(:actorUserId AS text) || ':' || CAST(:idempotencyKey AS text), 0))
            """, nativeQuery = true)
    Integer lockFieldOutbound(@Param("actorUserId") Long actorUserId, @Param("idempotencyKey") String idempotencyKey);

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

    // 판매 주문의 출고(OUTBOUND) 또는 입고(INBOUND) 원장. 주문마다 방향별로 한 번 반영하므로 라인마다 최대 한 건이다.
    @Query("""
            SELECT m FROM StockMovement m
            JOIN FETCH m.stock s
            JOIN FETCH s.warehouse
            WHERE m.referenceType = SALES_ORDER
              AND m.referenceId = :salesOrderId
              AND m.movementType = :movementType
            ORDER BY m.referenceLineNumber
            """)
    List<StockMovement> findSalesOrderMovements(@Param("salesOrderId") Long salesOrderId,
                                                @Param("movementType") StockMovementType movementType);

    // 같은 구매 주문의 입고 반영을 트랜잭션이 끝날 때까지 직렬화한다. 원장이 아직 없어 잠글 행이 없으므로 advisory lock을 쓴다.
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('PURCHASE_RECEIPT:' || CAST(:purchaseOrderId AS text), 0))",
            nativeQuery = true)
    Integer lockPurchaseReceipt(@Param("purchaseOrderId") Long purchaseOrderId);
}
