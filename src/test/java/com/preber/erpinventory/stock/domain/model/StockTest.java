package com.preber.erpinventory.stock.domain.model;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stockWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class StockTest {

    private final Warehouse warehouse = hqWithId(1L, "WH-HQ-001", "서울 창고");

    private static void assertErrorCode(Throwable thrown, StockErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("재고 조정")
    class AdjustTo {

        @Test
        @DisplayName("조정 후 수량으로 현재고를 바꾸고 예약 재고는 유지한다")
        void changesCurrentQuantity() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 30, 0);

            stock.adjustTo(30);

            assertThat(stock.getCurrentQuantity()).isEqualTo(30);
            assertThat(stock.getReservedQuantity()).isEqualTo(30);
        }

        @Test
        @DisplayName("결과가 음수면 STOCK_QUANTITY_OUT_OF_RANGE이고 현재고를 바꾸지 않는다")
        void rejectsNegative() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 5, 0, 0);

            Throwable thrown = catchThrowable(() -> stock.adjustTo(-1));

            assertErrorCode(thrown, StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(stock.getCurrentQuantity()).isEqualTo(5);
        }

        @Test
        @DisplayName("결과가 예약 재고보다 적으면 STOCK_BELOW_RESERVED다")
        void rejectsBelowReserved() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 30, 0);

            Throwable thrown = catchThrowable(() -> stock.adjustTo(29));

            assertErrorCode(thrown, StockErrorCode.STOCK_BELOW_RESERVED);
            assertThat(stock.getCurrentQuantity()).isEqualTo(100);
        }

        @Test
        @DisplayName("현재고와 같은 수량이면 STOCK_ADJUSTMENT_NO_CHANGE다")
        void rejectsNoChange() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 0, 0);

            Throwable thrown = catchThrowable(() -> stock.adjustTo(100));

            assertErrorCode(thrown, StockErrorCode.STOCK_ADJUSTMENT_NO_CHANGE);
        }
    }

    @Nested
    @DisplayName("입고 증가")
    class Increase {

        @Test
        @DisplayName("수량만큼 현재고를 늘린다")
        void addsQuantity() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 12, 0, 0);

            stock.increase(200);

            assertThat(stock.getCurrentQuantity()).isEqualTo(212);
        }

        @Test
        @DisplayName("0 이하 수량이면 STOCK_QUANTITY_OUT_OF_RANGE이고 현재고를 바꾸지 않는다")
        void rejectsNonPositive() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 12, 0, 0);

            assertErrorCode(catchThrowable(() -> stock.increase(0)), StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertErrorCode(catchThrowable(() -> stock.increase(-1)), StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(stock.getCurrentQuantity()).isEqualTo(12);
        }

        @Test
        @DisplayName("결과가 Long.MAX_VALUE를 넘으면 STOCK_QUANTITY_OUT_OF_RANGE이고 현재고를 바꾸지 않는다")
        void rejectsOverflow() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", Long.MAX_VALUE - 1, 0, 0);

            Throwable thrown = catchThrowable(() -> stock.increase(2));

            assertErrorCode(thrown, StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(stock.getCurrentQuantity()).isEqualTo(Long.MAX_VALUE - 1);
        }
    }

    @Nested
    @DisplayName("가용 재고")
    class AvailableQuantity {

        @Test
        @DisplayName("현재고에서 예약 재고를 뺀 수량이다")
        void subtractsReserved() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 30, 0);

            assertThat(stock.getAvailableQuantity()).isEqualTo(70);
        }
    }

    @Nested
    @DisplayName("출고 차감")
    class Decrease {

        @Test
        @DisplayName("수량만큼 현재고를 줄이고 예약 재고는 유지한다")
        void subtractsQuantity() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 12, 2, 0);

            stock.decrease(10);

            assertThat(stock.getCurrentQuantity()).isEqualTo(2);
            assertThat(stock.getReservedQuantity()).isEqualTo(2);
            assertThat(stock.getAvailableQuantity()).isZero();
        }

        @Test
        @DisplayName("가용 재고보다 많으면 STOCK_INSUFFICIENT이고 현재고를 바꾸지 않는다")
        void rejectsMoreThanAvailable() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 12, 3, 0);

            Throwable thrown = catchThrowable(() -> stock.decrease(10));

            assertErrorCode(thrown, StockErrorCode.STOCK_INSUFFICIENT);
            assertThat(stock.getCurrentQuantity()).isEqualTo(12);
        }

        @Test
        @DisplayName("0 이하 수량이면 STOCK_QUANTITY_OUT_OF_RANGE이고 현재고를 바꾸지 않는다")
        void rejectsNonPositive() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 12, 0, 0);

            assertErrorCode(catchThrowable(() -> stock.decrease(0)), StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertErrorCode(catchThrowable(() -> stock.decrease(-1)), StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(stock.getCurrentQuantity()).isEqualTo(12);
        }
    }

    @Nested
    @DisplayName("버전 검증")
    class ValidateVersion {

        @Test
        @DisplayName("요청 버전이 현재 버전과 같으면 통과한다")
        void passesSameVersion() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 0, 3);

            Throwable thrown = catchThrowable(() -> stock.validateVersion(3L));

            assertThat(thrown).isNull();
        }

        @Test
        @DisplayName("요청 버전이 다르거나 없으면 STOCK_VERSION_CONFLICT다")
        void rejectsDifferentVersion() {
            Stock stock = stockWithId(1L, warehouse, 10L, "SKU-10", 100, 0, 3);

            assertErrorCode(catchThrowable(() -> stock.validateVersion(2L)), StockErrorCode.STOCK_VERSION_CONFLICT);
            assertErrorCode(catchThrowable(() -> stock.validateVersion(null)), StockErrorCode.STOCK_VERSION_CONFLICT);
        }
    }
}
