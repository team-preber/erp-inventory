package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.model.QItemSnapshot.itemSnapshot;
import static com.preber.erpinventory.stock.domain.model.QStock.stock;
import static com.preber.erpinventory.stock.domain.model.QStockMovement.stockMovement;
import static com.preber.erpinventory.warehouse.domain.model.QWarehouse.warehouse;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.Expression;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@RequiredArgsConstructor
public class StockMovementRepositoryImpl implements StockMovementRepositoryCustom {

    private final JPAQueryFactory queryFactory;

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
    public Page<StockMovementSummaryQueryDto> search(StockMovementSearchCondition condition, String keyword,
                                                  SortSpec<StockMovementSortField> sort, Pageable pageable) {
        List<StockMovementSummaryQueryDto> content = queryFactory
                .select(new QStockMovementSummaryQueryDto(stockMovement.id, stock.itemSku, itemSnapshot.itemName,
                        warehouse.name, stockMovement.movementType, stockMovement.referenceType,
                        stockMovement.deltaQuantity, stockMovement.referenceNumber, stockMovement.createdAt))
                .from(stockMovement)
                .join(stockMovement.stock, stock)
                .join(stock.warehouse, warehouse)
                .leftJoin(itemSnapshot).on(itemSnapshot.itemId.eq(stock.itemId))
                .where(conditionsOf(condition))
                .where(keywordMatches(keyword))
                .orderBy(orderOf(sort))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        return PageableExecutionUtils.getPage(content, pageable, () -> countMatching(condition, keyword));
    }

    @Override
    public long countMatching(StockMovementSearchCondition condition, String keyword) {
        Long count = withFilter(queryFactory.select(stockMovement.count()), condition, keyword).fetchOne();
        return count == null ? 0 : count;
    }

    @Override
    public List<DailyMovementCountQueryDto> countByDays(StockMovementSearchCondition condition, String keyword,
                                                       Collection<LocalDate> days) {
        if (days.isEmpty()) {
            return List.of();
        }
        List<LocalDate> distinctDays = days.stream().distinct().toList();
        List<NumberExpression<Long>> counts = new ArrayList<>();
        BooleanBuilder selectedDays = new BooleanBuilder();
        for (LocalDate day : distinctDays) {
            BooleanExpression onDay = stockMovement.createdAt.goe(day.atStartOfDay(BusinessDate.ZONE).toInstant())
                    .and(stockMovement.createdAt.lt(day.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant()));
            selectedDays.or(onDay);
            counts.add(new CaseBuilder().when(onDay).then(stockMovement.id)
                    .otherwise(Expressions.nullExpression(Long.class)).count());
        }
        // 페이지에 포함된 날짜의 범위만 읽고 같은 검색 조건에서 한 번에 집계한다.
        Tuple totals = withFilter(queryFactory.select(counts.toArray(Expression<?>[]::new)), condition, keyword)
                .where(selectedDays)
                .fetchOne();
        List<DailyMovementCountQueryDto> results = new ArrayList<>();
        for (int index = 0; index < distinctDays.size(); index++) {
            Long count = totals == null ? null : totals.get(counts.get(index));
            results.add(new DailyMovementCountQueryDto(distinctDays.get(index), count == null ? 0 : count));
        }
        return results;
    }

    private <T> JPAQuery<T> withFilter(JPAQuery<T> query, StockMovementSearchCondition condition, String keyword) {
        query.from(stockMovement);
        // 전사 날짜 조회의 count에는 재고/창고/부품 조인이 필요 없다.
        if (condition.scopeWarehouseId() != null || condition.itemId() != null
                || condition.warehouseId() != null || condition.warehouseType() != null || keyword != null) {
            query.join(stockMovement.stock, stock);
        }
        if (condition.warehouseType() != null) {
            query.join(stock.warehouse, warehouse);
        }
        if (keyword != null) {
            query.leftJoin(itemSnapshot).on(itemSnapshot.itemId.eq(stock.itemId));
        }
        return query.where(conditionsOf(condition)).where(keywordMatches(keyword));
    }

    private BooleanExpression keywordMatches(String keyword) {
        return keyword == null ? null : stock.itemSku.containsIgnoreCase(keyword)
                .or(itemSnapshot.itemName.containsIgnoreCase(keyword));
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
                condition.itemId() == null ? null : stock.itemId.eq(condition.itemId()),
                warehouseIdEq(condition.warehouseId()),
                warehouseTypeEq(condition.warehouseType()),
                movementTypesMatch(condition.movementTypes()),
                condition.createdFrom() == null ? null : stockMovement.createdAt.goe(condition.createdFrom()),
                createdBefore(condition.createdTo())
        };
    }

    private BooleanExpression warehouseIdEq(Long warehouseId) {
        // 창고를 조인하지 않는 건수 쿼리에서도 쓰므로 재고의 창고 FK로 거른다.
        return warehouseId == null ? null : stock.warehouse.id.eq(warehouseId);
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
    // 부품명은 스냅샷 이름으로 정렬하고, 스냅샷이 없는 이력은 방향과 관계없이 마지막이다.
    private OrderSpecifier<?>[] orderOf(SortSpec<StockMovementSortField> sort) {
        ComparableExpressionBase<?> key = switch (sort.field()) {
            case CREATED_AT -> stockMovement.createdAt;
            case ITEM_NAME -> itemSnapshot.itemName;
            case WAREHOUSE_NAME -> warehouse.name;
            case MOVEMENT_TYPE -> movementTypeRank();
            case DELTA_QUANTITY -> stockMovement.deltaQuantity;
        };
        boolean idDescending = sort.field() == StockMovementSortField.CREATED_AT && !sort.isAscending();
        return new OrderSpecifier<?>[] {
                (sort.isAscending() ? key.asc() : key.desc()).nullsLast(),
                idDescending ? stockMovement.id.desc() : stockMovement.id.asc()
        };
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
