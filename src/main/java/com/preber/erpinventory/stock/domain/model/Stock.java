package com.preber.erpinventory.stock.domain.model;

import com.preber.erpinventory.global.entity.BaseTimeEntity;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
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

    // 수동 조정으로 현재고를 바꾼다. 결과는 0 이상이어야 하고 예약 재고보다 적을 수 없으며, 지금과 달라야 한다.
    public void adjustTo(long newQuantity) {
        if (newQuantity < 0) {
            throw new StockException(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
        }
        if (newQuantity < reservedQuantity) {
            throw new StockException(StockErrorCode.STOCK_BELOW_RESERVED);
        }
        if (newQuantity == currentQuantity) {
            throw new StockException(StockErrorCode.STOCK_ADJUSTMENT_NO_CHANGE);
        }
        this.currentQuantity = newQuantity;
    }

    // 입고 수량만큼 현재고를 늘린다. 수량은 1 이상이어야 하고 결과가 long 범위를 넘으면 안 된다.
    public void increase(long quantity) {
        if (quantity <= 0) {
            throw new StockException(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
        }
        try {
            this.currentQuantity = Math.addExact(currentQuantity, quantity);
        } catch (ArithmeticException exception) {
            throw new StockException(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
        }
    }

    // 예약되지 않아 출고할 수 있는 수량
    public long getAvailableQuantity() {
        return currentQuantity - reservedQuantity;
    }

    // 현장 출고 수량만큼 현재고를 줄인다. 수량은 1 이상이어야 하고 가용 재고(현재고 - 예약 재고)를 넘을 수 없다.
    public void decrease(long quantity) {
        if (quantity <= 0) {
            throw new StockException(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
        }
        if (quantity > getAvailableQuantity()) {
            throw new StockException(StockErrorCode.STOCK_INSUFFICIENT);
        }
        this.currentQuantity -= quantity;
    }

    // 조정 요청이 읽은 버전과 지금 버전이 같아야 한다. 새 재고 행을 만들 요청은 버전이 없어야 한다(null).
    public void validateVersion(Long expectedVersion) {
        if (!version.equals(expectedVersion)) {
            throw new StockException(StockErrorCode.STOCK_VERSION_CONFLICT);
        }
    }
}
