package com.preber.erpinventory.stock.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StockAdjustmentTypeTest {

    @ParameterizedTest(name = "{0}: 현재 {1}, 수량 {2} -> {3}")
    @CsvSource({
            "INCREASE, 100, 50, 150",
            "DECREASE, 100, 50, 50",
            "DECREASE, 10, 50, -40",
            "SET, 100, 7, 7",
            "SET, 100, 0, 0"
    })
    @DisplayName("증가는 더하고, 감소는 빼고, 설정은 수량을 그대로 쓴다")
    void appliesQuantity(StockAdjustmentType type, long current, long quantity, long expected) {
        assertThat(type.apply(current, quantity)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"INCREASE", "DECREASE"})
    @DisplayName("증가, 감소 수량이 0이면 STOCK_ADJUSTMENT_QUANTITY_ZERO다")
    void rejectsZeroQuantity(StockAdjustmentType type) {
        Throwable thrown = catchThrowable(() -> type.validateQuantity(0));

        assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_ADJUSTMENT_QUANTITY_ZERO));
    }

    @Test
    @DisplayName("SET은 수량 0을 허용하고, 증가, 감소는 1 이상을 허용한다")
    void allowsValidQuantity() {
        assertThatCode(() -> StockAdjustmentType.SET.validateQuantity(0)).doesNotThrowAnyException();
        assertThatCode(() -> StockAdjustmentType.INCREASE.validateQuantity(1)).doesNotThrowAnyException();
        assertThatCode(() -> StockAdjustmentType.DECREASE.validateQuantity(1)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("결과가 long 범위를 넘으면 STOCK_QUANTITY_OUT_OF_RANGE다")
    void rejectsOverflow() {
        Throwable thrown = catchThrowable(() -> StockAdjustmentType.INCREASE.apply(Long.MAX_VALUE, 1));

        assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE));
    }
}
