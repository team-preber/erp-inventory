package com.preber.erpinventory.warehouse.domain.model;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WarehouseTest {

    private static void assertErrorCode(Throwable thrown, WarehouseErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(WarehouseException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    private static Warehouse inactiveHq(Long id) {
        Warehouse hq = hqWithId(id, "WH-HQ-00" + id, "비활성 창고");
        hq.changeActive(false);
        return hq;
    }

    @Nested
    @DisplayName("창고 코드 발급")
    class CodeOf {

        @ParameterizedTest(name = "{0} {1} -> {2}")
        @CsvSource({
                "HQ, 1, WH-HQ-001",
                "BRANCH, 81, WH-BR-081",
                "HQ, 999, WH-HQ-999",
                "BRANCH, 1000, WH-BR-1000",
        })
        @DisplayName("일련번호를 최소 3자리로 0을 채우고 999를 넘으면 자르지 않고 자리수를 늘린다")
        void padsToThreeDigitsWithoutTruncating(WarehouseType type, long sequence, String expected) {
            assertThat(type.codeOf(sequence)).isEqualTo(expected);
        }

        @Test
        @DisplayName("기본 로케일이 다른 숫자를 쓰는 로케일이어도 ASCII 숫자로 만든다")
        void usesAsciiDigitsRegardlessOfDefaultLocale() {
            Locale original = Locale.getDefault(Locale.Category.FORMAT);
            try {
                Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));

                assertThat(WarehouseType.HQ.codeOf(1)).isEqualTo("WH-HQ-001");
            } finally {
                Locale.setDefault(Locale.Category.FORMAT, original);
            }
        }
    }

    @Nested
    @DisplayName("창고 생성")
    class Create {

        @Test
        @DisplayName("활성 HQ를 담당 공급 창고로 지정한 지점 창고는 활성 상태로 만들어진다")
        void createsActiveBranch() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");

            Warehouse branch = Warehouse.builder()
                    .code("WH-BR-001").name("강남지점").type(WarehouseType.BRANCH).supplyWarehouse(hq).build();

            assertThat(branch.isActive()).isTrue();
            assertThat(branch.getSupplyWarehouse()).isSameAs(hq);
        }

        @Test
        @DisplayName("HQ에 담당 공급 창고를 지정하면 INVALID_SUPPLY_WAREHOUSE")
        void rejectsHqWithSupplyWarehouse() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");

            Throwable thrown = catchThrowable(() -> Warehouse.builder()
                    .code("WH-HQ-002")
                    .name("부산 창고")
                    .type(WarehouseType.HQ)
                    .supplyWarehouse(hq)
                    .build());

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }

        @Test
        @DisplayName("BRANCH에 담당 공급 창고가 없으면 INVALID_SUPPLY_WAREHOUSE")
        void rejectsBranchWithoutSupplyWarehouse() {
            Throwable thrown = catchThrowable(() -> Warehouse.builder()
                    .code("WH-BR-001")
                    .name("강남지점")
                    .type(WarehouseType.BRANCH)
                    .build());

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }

        @Test
        @DisplayName("BRANCH의 담당 공급 창고가 BRANCH면 INVALID_SUPPLY_WAREHOUSE")
        void rejectsBranchSuppliedByBranch() {
            Warehouse other = branchWithId(2L, "WH-BR-001", "강남지점", hqWithId(1L, "WH-HQ-001", "서울 창고"));

            Throwable thrown = catchThrowable(() -> Warehouse.builder()
                    .code("WH-BR-002")
                    .name("서초지점")
                    .type(WarehouseType.BRANCH)
                    .supplyWarehouse(other)
                    .build());

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }

        @Test
        @DisplayName("BRANCH의 담당 공급 창고가 비활성이면 SUPPLY_WAREHOUSE_INACTIVE")
        void rejectsInactiveSupplyWarehouse() {
            Throwable thrown = catchThrowable(() -> Warehouse.builder()
                    .code("WH-BR-001")
                    .name("강남지점")
                    .type(WarehouseType.BRANCH)
                    .supplyWarehouse(inactiveHq(1L)).build());

            assertErrorCode(thrown, WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
        }
    }

    @Nested
    @DisplayName("창고 수정")
    class Update {

        @Test
        @DisplayName("담당 공급 창고를 생략하면 기존 담당 공급 창고를 유지하고 이름과 주소를 바꾼다")
        void keepsSupplyWarehouseWhenOmitted() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hq);

            branch.update("강남 1지점", null, null);

            assertThat(branch.getName()).isEqualTo("강남 1지점");
            assertThat(branch.getAddress()).isNull();
            assertThat(branch.getSupplyWarehouse()).isSameAs(hq);
        }

        @Test
        @DisplayName("다른 활성 HQ를 지정하면 담당 공급 창고를 바꾼다")
        void changesSupplyWarehouse() {
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hqWithId(1L, "WH-HQ-001", "서울 창고"));
            Warehouse busan = hqWithId(2L, "WH-HQ-002", "부산 창고");

            branch.update("강남지점", busan, "주소");

            assertThat(branch.getSupplyWarehouse()).isSameAs(busan);
        }

        @Test
        @DisplayName("기존 담당 공급 창고가 비활성이어도 같은 창고를 다시 보내면 수정할 수 있다")
        void allowsSameInactiveSupplyWarehouse() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hq);
            hq.changeActive(false);

            branch.update("강남 1지점", hqWithId(1L, "WH-HQ-001", "서울 창고"), null);

            assertThat(branch.getName()).isEqualTo("강남 1지점");
            assertThat(branch.getSupplyWarehouse()).isSameAs(hq);
        }

        @Test
        @DisplayName("비활성 HQ로 바꾸면 SUPPLY_WAREHOUSE_INACTIVE이고 값을 바꾸지 않는다")
        void rejectsInactiveNewSupplyWarehouse() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hq);

            Throwable thrown = catchThrowable(() -> branch.update("강남 1지점", inactiveHq(2L), null));

            assertErrorCode(thrown, WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
            assertThat(branch.getName()).isEqualTo("강남지점");
            assertThat(branch.getSupplyWarehouse()).isSameAs(hq);
        }

        @Test
        @DisplayName("자기 자신을 담당 공급 창고로 지정하면 INVALID_SUPPLY_WAREHOUSE")
        void rejectsSelfReference() {
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hqWithId(1L, "WH-HQ-001", "서울 창고"));

            Throwable thrown = catchThrowable(() -> branch.update("강남지점", branch, null));

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }

        @Test
        @DisplayName("HQ에 담당 공급 창고를 지정하면 INVALID_SUPPLY_WAREHOUSE")
        void rejectsSupplyWarehouseOnHq() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");

            Throwable thrown = catchThrowable(() -> hq.update("서울 창고", hqWithId(2L, "WH-HQ-002", "부산 창고"), null));

            assertErrorCode(thrown, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
    }

    @Nested
    @DisplayName("활성 상태 변경")
    class ChangeActive {

        @Test
        @DisplayName("담당 공급 창고가 비활성인 BRANCH를 활성화하면 SUPPLY_WAREHOUSE_INACTIVE")
        void rejectsReactivatingBranchOfInactiveHq() {
            Warehouse hq = hqWithId(1L, "WH-HQ-001", "서울 창고");
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hq);
            branch.changeActive(false);
            hq.changeActive(false);

            Throwable thrown = catchThrowable(() -> branch.changeActive(true));

            assertErrorCode(thrown, WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
            assertThat(branch.isActive()).isFalse();
        }

        @Test
        @DisplayName("담당 공급 창고가 활성이면 BRANCH를 다시 활성화한다")
        void reactivatesBranch() {
            Warehouse branch = branchWithId(10L, "WH-BR-001", "강남지점", hqWithId(1L, "WH-HQ-001", "서울 창고"));
            branch.changeActive(false);

            branch.changeActive(true);

            assertThat(branch.isActive()).isTrue();
        }
    }
}
