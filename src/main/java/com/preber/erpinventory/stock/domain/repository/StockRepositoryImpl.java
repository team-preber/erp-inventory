package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.model.QStock.stock;
import static com.preber.erpinventory.stock.domain.model.QStockMovement.stockMovement;
import static com.preber.erpinventory.warehouse.domain.model.QWarehouse.warehouse;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class StockRepositoryImpl implements StockRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public List<StockQueryDto> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds) {
        return queryFactory
                .select(Projections.constructor(StockQueryDto.class,
                        stock.id,
                        stock.itemId,
                        stock.itemSku,
                        warehouse.id,
                        warehouse.name,
                        stock.currentQuantity,
                        JPAExpressions.select(stockMovement.createdAt.max())
                                .from(stockMovement)
                                .where(stockMovement.stock.id.eq(stock.id),
                                        stockMovement.movementType.eq(StockMovementType.ADJUST))))
                .from(stock)
                .join(stock.warehouse, warehouse)
                .where(warehouse.active.isTrue(),
                        warehouseIdEq(scopeWarehouseId),
                        warehouseIdIn(warehouseIds))
                .fetch();
    }

    @Override
    public List<Stock> findActiveWarehouseStocksOfItem(Long itemId, Long scopeWarehouseId) {
        return queryFactory
                .selectFrom(stock)
                .join(stock.warehouse, warehouse).fetchJoin()
                .where(stock.itemId.eq(itemId),
                        warehouse.active.isTrue(),
                        warehouseIdEq(scopeWarehouseId))
                .orderBy(warehouse.id.asc())
                .fetch();
    }

    @Override
    public List<StockItemSkuQueryDto> findItemSkus(Long scopeWarehouseId) {
        return queryFactory
                .selectDistinct(Projections.constructor(StockItemSkuQueryDto.class, stock.itemId, stock.itemSku))
                .from(stock)
                .where(scopeWarehouseId == null ? null : stock.warehouse.id.eq(scopeWarehouseId))
                .fetch();
    }

    private BooleanExpression warehouseIdEq(Long warehouseId) {
        return warehouseId == null ? null : warehouse.id.eq(warehouseId);
    }

    private BooleanExpression warehouseIdIn(Collection<Long> warehouseIds) {
        return warehouseIds == null || warehouseIds.isEmpty() ? null : warehouse.id.in(warehouseIds);
    }
}
