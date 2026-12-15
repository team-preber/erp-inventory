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
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class StockRepositoryImpl implements StockRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public List<StockListRow> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds) {
        return queryFactory
                .select(Projections.constructor(StockListRow.class,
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
    public Map<Long, String> findItemSkus(Long scopeWarehouseId) {
        return queryFactory
                .selectDistinct(stock.itemId, stock.itemSku)
                .from(stock)
                .where(scopeWarehouseId == null ? null : stock.warehouse.id.eq(scopeWarehouseId))
                .fetch().stream()
                // 부품 코드는 Item에서 바뀌지 않아 부품마다 하나다.
                .collect(Collectors.toMap(row -> row.get(stock.itemId), row -> row.get(stock.itemSku),
                        (first, second) -> first));
    }

    private BooleanExpression warehouseIdEq(Long warehouseId) {
        return warehouseId == null ? null : warehouse.id.eq(warehouseId);
    }

    private BooleanExpression warehouseIdIn(Collection<Long> warehouseIds) {
        return warehouseIds == null || warehouseIds.isEmpty() ? null : warehouse.id.in(warehouseIds);
    }
}
