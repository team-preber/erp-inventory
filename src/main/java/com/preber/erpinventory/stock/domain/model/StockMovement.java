package com.preber.erpinventory.stock.domain.model;

import com.preber.erpinventory.global.entity.BaseCreatedTimeEntity;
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
@Table(name = "stock_movements")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMovement extends BaseCreatedTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "stock_id", nullable = false)
    private Stock stock;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 20)
    private StockMovementType movementType;

    @Column(name = "delta_quantity", nullable = false)
    private long deltaQuantity;

    @Column(name = "previous_quantity", nullable = false)
    private long previousQuantity;

    @Column(name = "new_quantity", nullable = false)
    private long newQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "reference_type", nullable = false, length = 30)
    private StockReferenceType referenceType;

    @Column(name = "reference_id")
    private Long referenceId;

    @Column(name = "reference_number", length = 50)
    private String referenceNumber;

    @Column(name = "reference_line_number")
    private Integer referenceLineNumber;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(columnDefinition = "TEXT")
    private String memo;

    @Enumerated(EnumType.STRING)
    @Column(name = "input_method", length = 20)
    private StockInputMethod inputMethod;

    @Column(name = "unit_price")
    private Long unitPrice;

    @Column(name = "actor_user_id", nullable = false)
    private Long actorUserId;

    @Column(name = "idempotency_key", unique = true, length = 150)
    private String idempotencyKey;

    @Builder
    private StockMovement(Stock stock, StockMovementType movementType, long deltaQuantity,
                          long previousQuantity, StockReferenceType referenceType,
                          Long referenceId, String referenceNumber, Integer referenceLineNumber, String reason, String memo,
                          StockInputMethod inputMethod, Long unitPrice,
                          Long actorUserId, String idempotencyKey) {
        this.stock = stock;
        this.movementType = movementType;
        this.deltaQuantity = deltaQuantity;
        this.previousQuantity = previousQuantity;
        this.newQuantity = previousQuantity + deltaQuantity;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.referenceNumber = referenceNumber;
        this.referenceLineNumber = referenceLineNumber;
        this.reason = reason;
        this.memo = memo;
        this.inputMethod = inputMethod;
        this.unitPrice = unitPrice;
        this.actorUserId = actorUserId;
        this.idempotencyKey = idempotencyKey;
    }

    public StockMovementResponseType getResponseType() {
        return StockMovementResponseType.of(movementType, referenceType, deltaQuantity);
    }
}
