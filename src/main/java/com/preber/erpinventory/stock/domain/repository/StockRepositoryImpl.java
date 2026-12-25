package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.model.QItemSnapshot.itemSnapshot;
import static com.preber.erpinventory.stock.domain.model.QStock.stock;
import static com.preber.erpinventory.stock.domain.model.QStockMovement.stockMovement;
import static com.preber.erpinventory.warehouse.domain.model.QWarehouse.warehouse;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.JPQLSubQuery;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;

@RequiredArgsConstructor
public class StockRepositoryImpl implements StockRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public List<StockSummaryQueryDto> search(StockSearchCondition condition, SortSpec<StockSortField> sort,
                                             Pageable pageable) {
        return withExistingSnapshot(selectSummary())
                .where(conditionsOf(condition))
                .orderBy(orderOf(sort))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();
    }

    private JPAQuery<StockSummaryQueryDto> selectSummary() {
        return queryFactory.select(new QStockSummaryQueryDto(
                stock.id, stock.itemId, stock.itemSku, itemSnapshot.itemName, warehouse.id, warehouse.name,
                stock.currentQuantity, safetyQuantity(), lastAdjustedAt()));
    }

    @Override
    public long countMatching(StockSearchCondition condition) {
        // 검색어가 있으면 내부 조인으로 맞는 부품을 먼저 찾고 그 부품의 재고만 센다.
        // 없으면 외부 조인을 쓴다. 스냅샷을 쓰지 않는 조건이면 PostgreSQL이 조인을 생략한다.
        JPAQuery<Long> query = queryFactory.select(stock.count());
        Long count = (hasKeyword(condition.keyword()) ? withExistingSnapshot(query) : withSnapshot(query))
                .where(conditionsOf(condition)).fetchOne();
        return count == null ? 0 : count;
    }

    @Override
    public StockOverviewQueryDto aggregateActiveWarehouseStocks(Long scopeWarehouseId) {
        NumberExpression<Long> activeSku = new CaseBuilder()
                .when(itemSnapshot.active.isTrue()).then(stock.itemId).otherwise(Expressions.nullExpression(Long.class));
        NumberExpression<Long> lowStock = new CaseBuilder()
                .when(stock.currentQuantity.lt(safetyQuantity()))
                .then(stock.id).otherwise(Expressions.nullExpression(Long.class));
        NumberExpression<Long> outOfStock = new CaseBuilder()
                .when(stock.currentQuantity.eq(0L)).then(stock.id).otherwise(Expressions.nullExpression(Long.class));
        return withSnapshot(queryFactory.select(new QStockOverviewQueryDto(
                activeSku.countDistinct(), lowStock.count(), outOfStock.count())))
                .where(warehouse.active.isTrue(), warehouseIdEq(scopeWarehouseId))
                .fetchOne();
    }

    private <T> JPAQuery<T> withSnapshot(JPAQuery<T> query) {
        return query.from(stock)
                .join(stock.warehouse, warehouse)
                .leftJoin(itemSnapshot).on(itemSnapshot.itemId.eq(stock.itemId));
    }

    // 부품을 등록하면 스냅샷이 생기므로 재고의 부품에는 스냅샷이 있다고 본다. 없는 재고는 목록에 나오지 않는다.
    // 내부 조인이어야 PostgreSQL이 부품명 인덱스 순서로 읽다가 한 페이지에서 멈춘다.
    private <T> JPAQuery<T> withExistingSnapshot(JPAQuery<T> query) {
        return query.from(stock)
                .join(stock.warehouse, warehouse)
                .join(itemSnapshot).on(itemSnapshot.itemId.eq(stock.itemId));
    }

    private BooleanExpression[] conditionsOf(StockSearchCondition condition) {
        return new BooleanExpression[] {
                warehouse.active.isTrue(),
                warehouseIdEq(condition.scopeWarehouseId()),
                warehouseIdIn(condition.warehouseIds()),
                keywordMatches(condition),
                statusMatches(condition.status())
        };
    }

    private BooleanExpression keywordMatches(StockSearchCondition condition) {
        String keyword = condition.keyword();
        if (!hasKeyword(keyword)) {
            return null;
        }
        return itemSnapshot.sku.containsIgnoreCase(keyword).or(itemSnapshot.itemName.containsIgnoreCase(keyword));
    }

    private static boolean hasKeyword(String keyword) {
        return keyword != null && !keyword.isBlank();
    }

    private NumberExpression<Long> safetyQuantity() {
        return itemSnapshot.safetyQuantity.coalesce(0L);
    }

    private BooleanExpression isOverstock() {
        NumberExpression<Long> safety = safetyQuantity();
        return safety.gt(0L).and(stock.currentQuantity.doubleValue().gt(safety.doubleValue().multiply(2.5)));
    }

    private BooleanExpression statusMatches(StockStatusFilter status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case OUT_OF_STOCK -> stock.currentQuantity.eq(0L);
            case LOW -> stock.currentQuantity.lt(safetyQuantity());
            case NORMAL -> stock.currentQuantity.gt(0L)
                    .and(stock.currentQuantity.goe(safetyQuantity())).and(isOverstock().not());
            case OVERSTOCK -> isOverstock();
        };
    }

    // 화면의 StockStatus 순서와 판정 규칙을 유지한다.
    private NumberExpression<Integer> statusRank() {
        return new CaseBuilder()
                .when(stock.currentQuantity.eq(0L)).then(StockStatusFilter.OUT_OF_STOCK.ordinal())
                .when(stock.currentQuantity.lt(safetyQuantity())).then(StockStatusFilter.LOW.ordinal())
                .when(isOverstock()).then(StockStatusFilter.OVERSTOCK.ordinal())
                .otherwise(StockStatusFilter.NORMAL.ordinal());
    }

    private OrderSpecifier<?>[] orderOf(SortSpec<StockSortField> sort) {
        boolean ascending = sort.isAscending();
        if (sort.field() == StockSortField.LAST_ADJUSTED_AT) {
            OrderSpecifier<Instant> adjustedAtOrder = new OrderSpecifier<>(
                    ascending ? Order.ASC : Order.DESC, lastAdjustedAt(), OrderSpecifier.NullHandling.NullsLast);
            return new OrderSpecifier<?>[] {adjustedAtOrder, ascending ? stock.id.asc() : stock.id.desc()};
        }
        if (sort.field() == StockSortField.SHORTAGE_PRIORITY) {
            // 안전재고 0인 행의 비율은 양의 무한대와 같은 순서다.
            NumberExpression<Double> ratio = stock.currentQuantity.doubleValue()
                    .divide(safetyQuantity().doubleValue().nullif(0.0));
            return new OrderSpecifier<?>[] {
                    ascending ? statusRank().asc() : statusRank().desc(),
                    ascending ? ratio.asc().nullsLast() : ratio.desc().nullsFirst(),
                    stock.id.asc()
            };
        }
        ComparableExpressionBase<?> key = switch (sort.field()) {
            case ITEM_SKU -> stock.itemSku;
            case ITEM_NAME -> itemSnapshot.itemName;
            case WAREHOUSE_NAME -> warehouse.name;
            case CURRENT_QUANTITY -> stock.currentQuantity;
            case SAFETY_QUANTITY -> safetyQuantity();
            case STATUS -> statusRank();
            default -> throw new IllegalArgumentException("Unsupported sort field: " + sort.field());
        };
        // 정렬 값은 모두 NULL이 아니다. NULLS LAST를 붙이면 내림차순에서 인덱스 순서로 읽지 못한다.
        return new OrderSpecifier<?>[] {ascending ? key.asc() : key.desc(), stock.id.asc()};
    }

    private JPQLSubQuery<Instant> lastAdjustedAt() {
        return JPAExpressions.select(stockMovement.createdAt.max())
                .from(stockMovement)
                .where(stockMovement.stock.id.eq(stock.id), stockMovement.movementType.eq(StockMovementType.ADJUST));
    }

    @Override
    public List<StockQueryDto> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds) {
        return queryFactory
                .select(new QStockQueryDto(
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
    public List<StockItemOptionQueryDto> searchItemOptions(StockItemOptionCondition condition, boolean ascending,
                                                           Pageable pageable) {
        NumberExpression<Long> quantity = stock.currentQuantity.coalesce(0L);
        NumberExpression<Integer> unstockedLast = new CaseBuilder().when(stock.id.isNull()).then(1).otherwise(0);
        NumberExpression<Integer> zeroSafetyLast = new CaseBuilder()
                .when(itemSnapshot.safetyQuantity.eq(0L)).then(1).otherwise(0);
        // 안전재고 0은 앞 정렬 키로 이미 묶었으므로 비율은 비워 둔다.
        NumberExpression<BigDecimal> ratio = Expressions.numberTemplate(BigDecimal.class,
                "cast({0} as BigDecimal) / nullif({1}, 0)", quantity, itemSnapshot.safetyQuantity);

        // 재고 행이 없는 부품은 방향과 관계없이 뒤로, 안전재고 0은 각 묶음의 끝으로 보내고 비율이 같으면 부품 ID 순서다.
        return withWarehouseStock(queryFactory.select(new QStockItemOptionQueryDto(
                itemSnapshot.itemId, itemSnapshot.categoryId,
                new CaseBuilder().when(stock.id.isNotNull()).then(true).otherwise(false),
                quantity, itemSnapshot.safetyQuantity)), condition.warehouseId())
                .where(itemOptionConditionsOf(condition))
                .where(condition.shortageOnly() ? itemOptionShortage() : null)
                .orderBy(unstockedLast.asc(), zeroSafetyLast.asc(), ascending ? ratio.asc() : ratio.desc(),
                        itemSnapshot.itemId.asc())
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();
    }

    @Override
    public StockItemOptionCountQueryDto countItemOptions(StockItemOptionCondition condition) {
        NumberExpression<Long> shortage = new CaseBuilder()
                .when(itemOptionShortage()).then(itemSnapshot.itemId).otherwise(Expressions.nullExpression(Long.class));
        return withWarehouseStock(queryFactory.select(new QStockItemOptionCountQueryDto(
                itemSnapshot.itemId.count(), shortage.count())), condition.warehouseId())
                .where(itemOptionConditionsOf(condition))
                .fetchOne();
    }

    // 재고 행이 없는 활성 부품도 후보이므로 스냅샷에서 시작해 선택한 창고의 재고만 붙인다.
    private <T> JPAQuery<T> withWarehouseStock(JPAQuery<T> query, Long warehouseId) {
        return query.from(itemSnapshot)
                .leftJoin(stock).on(stock.itemId.eq(itemSnapshot.itemId), stock.warehouse.id.eq(warehouseId));
    }

    private BooleanExpression[] itemOptionConditionsOf(StockItemOptionCondition condition) {
        return new BooleanExpression[] {
                itemSnapshot.active.isTrue(),
                itemOptionKeywordMatches(condition.keyword()),
                itemOptionCategoryIn(condition.categoryIds())
        };
    }

    // 부족은 재고 목록과 같은 기준이다. 재고 행이 없는 부품은 창고가 다루지 않는 부품이라 부족으로 보지 않는다.
    private BooleanExpression itemOptionShortage() {
        return stock.id.isNotNull().and(stock.currentQuantity.lt(itemSnapshot.safetyQuantity));
    }

    // containsIgnoreCase는 LIKE 특수문자(%, _)를 이스케이프하므로 입력 글자 그대로 찾는다.
    private BooleanExpression itemOptionKeywordMatches(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String value = keyword.strip();
        return itemSnapshot.itemName.containsIgnoreCase(value).or(itemSnapshot.sku.containsIgnoreCase(value));
    }

    private BooleanExpression itemOptionCategoryIn(List<Long> categoryIds) {
        if (categoryIds == null) {
            return null;
        }
        return itemSnapshot.categoryId.in(categoryIds);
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

    private BooleanExpression warehouseIdEq(Long warehouseId) {
        return warehouseId == null ? null : warehouse.id.eq(warehouseId);
    }

    private BooleanExpression warehouseIdIn(Collection<Long> warehouseIds) {
        return warehouseIds == null || warehouseIds.isEmpty() ? null : warehouse.id.in(warehouseIds);
    }
}
