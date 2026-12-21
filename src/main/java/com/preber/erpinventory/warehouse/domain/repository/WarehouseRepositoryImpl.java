package com.preber.erpinventory.warehouse.domain.repository;

import static com.preber.erpinventory.warehouse.domain.model.QWarehouse.warehouse;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.warehouse.domain.model.QWarehouse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@RequiredArgsConstructor
public class WarehouseRepositoryImpl implements WarehouseRepositoryCustom {

    private static final QWarehouse supplyWarehouse = new QWarehouse("supplyWarehouse");

    private final JPAQueryFactory queryFactory;

    @Override
    public Page<Warehouse> search(WarehouseSearchCondition condition, SortSpec<WarehouseSortField> sort,
                                  Pageable pageable) {
        BooleanExpression[] where = conditionsOf(condition);

        List<Warehouse> content = queryFactory
                .selectFrom(warehouse)
                .leftJoin(warehouse.supplyWarehouse, supplyWarehouse).fetchJoin()
                .where(where)
                .orderBy(orderOf(sort))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> countQuery = queryFactory
                .select(warehouse.count())
                .from(warehouse)
                .where(where);

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    private BooleanExpression[] conditionsOf(WarehouseSearchCondition condition) {
        return new BooleanExpression[] {
                keywordContains(condition.keyword()),
                typeEq(condition.type()),
                activeEq(condition.active()),
                supplyWarehouseIdEq(condition.supplyWarehouseId())
        };
    }

    // containsIgnoreCase는 LIKE 특수문자(%, _)를 이스케이프하므로 입력 글자 그대로 찾는다.
    private BooleanExpression keywordContains(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String value = keyword.strip();
        return warehouse.name.containsIgnoreCase(value).or(warehouse.code.containsIgnoreCase(value));
    }

    private BooleanExpression typeEq(WarehouseType type) {
        return type == null ? null : warehouse.type.eq(type);
    }

    private BooleanExpression activeEq(Boolean active) {
        return active == null ? null : warehouse.active.eq(active);
    }

    // 외래 키 컬럼으로 비교하므로 카운트 쿼리에 담당 공급 창고 조인이 필요 없다.
    private BooleanExpression supplyWarehouseIdEq(Long supplyWarehouseId) {
        return supplyWarehouseId == null ? null : warehouse.supplyWarehouse.id.eq(supplyWarehouseId);
    }

    // 동률은 id 오름차순으로 고정한다.
    private OrderSpecifier<?>[] orderOf(SortSpec<WarehouseSortField> sort) {
        ComparableExpressionBase<?> key = switch (sort.field()) {
            case CODE -> warehouse.code;
            case NAME -> warehouse.name;
            case ACTIVE -> warehouse.active;
        };
        return new OrderSpecifier<?>[] {
                sort.isAscending() ? key.asc() : key.desc(),
                warehouse.id.asc()
        };
    }
}
