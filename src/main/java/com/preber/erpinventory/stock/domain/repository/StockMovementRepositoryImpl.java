package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.model.QStock.stock;
import static com.preber.erpinventory.stock.domain.model.QStockMovement.stockMovement;
import static com.preber.erpinventory.warehouse.domain.model.QWarehouse.warehouse;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@RequiredArgsConstructor
public class StockMovementRepositoryImpl implements StockMovementRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public Page<StockMovement> search(StockMovementSearchCondition condition, SortSpec<StockMovementSortField> sort,
                                      Map<Long, Integer> itemNameOrder, Pageable pageable) {
        BooleanExpression[] where = conditionsOf(condition);

        List<StockMovement> content = queryFactory
                .selectFrom(stockMovement)
                .join(stockMovement.stock, stock).fetchJoin()
                .join(stock.warehouse, warehouse).fetchJoin()
                .where(where)
                .orderBy(orderOf(sort, itemNameOrder))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        return PageableExecutionUtils.getPage(content, pageable, () -> countMatching(condition));
    }

    @Override
    public long countMatching(StockMovementSearchCondition condition) {
        JPAQuery<Long> countQuery = queryFactory
                .select(stockMovement.count())
                .from(stockMovement)
                .join(stockMovement.stock, stock)
                .join(stock.warehouse, warehouse)
                .where(conditionsOf(condition));
        Long count = countQuery.fetchOne();
        return count == null ? 0 : count;
    }

    @Override
    public List<StockMovement> findRecentOfItem(Long itemId, Long scopeWarehouseId, int limit) {
        return queryFactory
                .selectFrom(stockMovement)
                .join(stockMovement.stock, stock).fetchJoin()
                .join(stock.warehouse, warehouse).fetchJoin()
                .where(stock.itemId.eq(itemId), warehouseIdEq(scopeWarehouseId))
                .orderBy(stockMovement.createdAt.desc(), stockMovement.id.desc())
                .limit(limit)
                .fetch();
    }

    // 등록마다 사유가 하나라 작업 번호로만 묶고 사유는 MIN으로 그 값을 그대로 가져온다.
    // 현장 출고 원장은 DB 제약으로 단가가 항상 있어 금액 합은 수량 x 단가의 합이다.
    @Override
    public List<FieldOutboundWorkOrderQueryDto> summarizeFieldOutboundWorkOrders(Long warehouseId, Instant from,
                                                                                 Instant to) {
        NumberExpression<Long> quantity = stockMovement.deltaQuantity.negate();
        return queryFactory
                .select(new QFieldOutboundWorkOrderQueryDto(
                        stockMovement.referenceNumber,
                        stockMovement.reason.min(),
                        stockMovement.createdAt.min(),
                        quantity.sumLong().coalesce(0L),
                        quantity.multiply(stockMovement.unitPrice).sumLong().coalesce(0L)))
                .from(stockMovement)
                .join(stockMovement.stock, stock)
                .where(fieldOutboundOf(warehouseId, from, to))
                .groupBy(stockMovement.referenceNumber)
                .fetch();
    }

    @Override
    public List<StockMovement> findFieldOutbounds(Long warehouseId, Instant from, Instant to, int limit) {
        return queryFactory
                .selectFrom(stockMovement)
                .join(stockMovement.stock, stock).fetchJoin()
                .where(fieldOutboundOf(warehouseId, from, to))
                .orderBy(stockMovement.createdAt.desc(), stockMovement.id.desc())
                .limit(limit)
                .fetch();
    }

    @Override
    public List<ItemOutboundQuantityQueryDto> sumFieldOutboundQuantitiesByItem(Long warehouseId, Instant from,
                                                                               Instant to) {
        return queryFactory
                .select(new QItemOutboundQuantityQueryDto(
                        stock.itemId,
                        stockMovement.deltaQuantity.negate().sumLong().coalesce(0L)))
                .from(stockMovement)
                .join(stockMovement.stock, stock)
                .where(fieldOutboundOf(warehouseId, from, to))
                .groupBy(stock.itemId)
                .fetch();
    }

    // 대시보드 현장 출고 대상. 등록 방식(바코드, 수동)과 관계없이 원천 유형이 FIELD_OUTBOUND인 이력이다.
    private BooleanExpression[] fieldOutboundOf(Long warehouseId, Instant from, Instant to) {
        return new BooleanExpression[] {
                stock.warehouse.id.eq(warehouseId),
                stockMovement.referenceType.eq(StockReferenceType.FIELD_OUTBOUND),
                stockMovement.createdAt.goe(from),
                stockMovement.createdAt.lt(to)
        };
    }

    private BooleanExpression[] conditionsOf(StockMovementSearchCondition condition) {
        return new BooleanExpression[] {
                warehouseIdEq(condition.scopeWarehouseId()),
                itemIdIn(condition.itemIds()),
                condition.itemId() == null ? null : stock.itemId.eq(condition.itemId()),
                warehouseIdEq(condition.warehouseId()),
                warehouseTypeEq(condition.warehouseType()),
                movementTypesMatch(condition.movementTypes()),
                condition.createdFrom() == null ? null : stockMovement.createdAt.goe(condition.createdFrom()),
                createdBefore(condition.createdTo())
        };
    }

    private BooleanExpression warehouseIdEq(Long warehouseId) {
        return warehouseId == null ? null : warehouse.id.eq(warehouseId);
    }

    private BooleanExpression itemIdIn(Collection<Long> itemIds) {
        return itemIds == null ? null : stock.itemId.in(itemIds);
    }

    private BooleanExpression warehouseTypeEq(WarehouseType type) {
        return type == null ? null : warehouse.type.eq(type);
    }

    private BooleanExpression createdBefore(Instant to) {
        return to == null ? null : stockMovement.createdAt.lt(to);
    }

    private BooleanExpression movementTypesMatch(Set<StockMovementResponseType> types) {
        if (types == null || types.isEmpty()) {
            return null;
        }
        BooleanExpression matched = null;
        for (StockMovementResponseType type : types) {
            BooleanExpression typeMatched = movementTypeFilter(type);
            matched = matched == null ? typeMatched : matched.or(typeMatched);
        }
        return matched;
    }

    // 검색 필터 규칙. OUTBOUND는 화면 정책대로 일반 출고와 현장 출고를 함께 찾는다.
    // 나머지는 StockMovementResponseType.of의 계산 결과와 정확히 같은 행을 찾는다.
    private BooleanExpression movementTypeFilter(StockMovementResponseType type) {
        return switch (type) {
            case INBOUND -> stockMovement.movementType.eq(StockMovementType.INBOUND).or(transferIncrease());
            case OUTBOUND -> stockMovement.movementType.eq(StockMovementType.OUTBOUND).or(transferDecrease());
            case FIELD_OUTBOUND -> fieldOutbound();
            case ADJUST -> stockMovement.movementType.eq(StockMovementType.ADJUST);
        };
    }

    private BooleanExpression fieldOutbound() {
        return stockMovement.movementType.eq(StockMovementType.OUTBOUND)
                .and(stockMovement.referenceType.eq(StockReferenceType.FIELD_OUTBOUND));
    }

    private BooleanExpression transferIncrease() {
        return stockMovement.movementType.eq(StockMovementType.TRANSFER).and(stockMovement.deltaQuantity.gt(0L));
    }

    private BooleanExpression transferDecrease() {
        return stockMovement.movementType.eq(StockMovementType.TRANSFER).and(stockMovement.deltaQuantity.lt(0L));
    }

    // 동률은 id 오름차순으로 고정한다. 기록 시각 내림차순만 id도 내림차순이다.
    private OrderSpecifier<?>[] orderOf(SortSpec<StockMovementSortField> sort, Map<Long, Integer> itemNameOrder) {
        if (sort.field() == StockMovementSortField.ITEM_NAME && (itemNameOrder == null || itemNameOrder.isEmpty())) {
            return new OrderSpecifier<?>[] {stockMovement.id.asc()};
        }

        ComparableExpressionBase<?> key = switch (sort.field()) {
            case CREATED_AT -> stockMovement.createdAt;
            case ITEM_NAME -> itemNameRank(itemNameOrder, sort.isAscending());
            case WAREHOUSE_NAME -> warehouse.name;
            case MOVEMENT_TYPE -> movementTypeRank();
            case DELTA_QUANTITY -> stockMovement.deltaQuantity;
        };
        boolean idDescending = sort.field() == StockMovementSortField.CREATED_AT && !sort.isAscending();
        return new OrderSpecifier<?>[] {
                sort.isAscending() ? key.asc() : key.desc(),
                idDescending ? stockMovement.id.desc() : stockMovement.id.asc()
        };
    }

    // 실제 순위는 0부터 시작한다. 순위가 없는 부품은 정렬 방향에 따라 맨 뒤로 보낸다.
    private NumberExpression<Integer> itemNameRank(Map<Long, Integer> itemNameOrder, boolean ascending) {
        CaseBuilder.Cases<Integer, NumberExpression<Integer>> cases = null;
        for (Map.Entry<Long, Integer> entry : itemNameOrder.entrySet()) {
            BooleanExpression itemMatched = stock.itemId.eq(entry.getKey());
            if (cases == null) {
                cases = new CaseBuilder().when(itemMatched).then(entry.getValue());
            } else {
                cases = cases.when(itemMatched).then(entry.getValue());
            }
        }
        return cases.otherwise(ascending ? Integer.MAX_VALUE : -1);
    }

    // StockMovementResponseType.of와 같은 규칙으로 화면 유형의 선언 순서를 순위로 쓴다.
    private NumberExpression<Integer> movementTypeRank() {
        return new CaseBuilder()
                .when(stockMovement.movementType.eq(StockMovementType.INBOUND).or(transferIncrease()))
                .then(StockMovementResponseType.INBOUND.ordinal())
                .when(fieldOutbound())
                .then(StockMovementResponseType.FIELD_OUTBOUND.ordinal())
                .when(stockMovement.movementType.eq(StockMovementType.OUTBOUND).or(transferDecrease()))
                .then(StockMovementResponseType.OUTBOUND.ordinal())
                .otherwise(StockMovementResponseType.ADJUST.ordinal());
    }
}
