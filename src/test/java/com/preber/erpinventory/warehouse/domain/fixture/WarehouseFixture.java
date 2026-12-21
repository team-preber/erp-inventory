package com.preber.erpinventory.warehouse.domain.fixture;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 테스트용 창고를 만든다.
 * DB에 저장할 창고는 {@link #hq}, {@link #branch}로, 저장하지 않는 단위 테스트용 창고는 {@code ...WithId}로 만든다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WarehouseFixture {

    public static Warehouse hq(String code, String name) {
        return Warehouse.builder()
                .code(code)
                .name(name)
                .type(WarehouseType.HQ)
                .address("서울특별시 영등포구")
                .build();
    }

    // 담당 공급 창고는 활성 HQ여야 한다.
    public static Warehouse branch(String code, String name, Warehouse supplyWarehouse) {
        return Warehouse.builder()
                .code(code)
                .name(name)
                .type(WarehouseType.BRANCH)
                .supplyWarehouse(supplyWarehouse)
                .address("서울특별시 강남구")
                .build();
    }

    public static Warehouse hqWithId(Long id, String code, String name) {
        return withId(hq(code, name), id);
    }

    public static Warehouse branchWithId(Long id, String code, String name, Warehouse supplyWarehouse) {
        return withId(branch(code, name, supplyWarehouse), id);
    }

    private static Warehouse withId(Warehouse warehouse, Long id) {
        ReflectionTestUtils.setField(warehouse, "id", id);
        return warehouse;
    }
}
