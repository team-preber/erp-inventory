package com.preber.erpinventory.stock.api.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StockStatusTest {

    @ParameterizedTest(name = "현재고 {0}, 안전재고 {1} -> {2}")
    @CsvSource({
            "0, 50, OUT_OF_STOCK",
            "0, 0, OUT_OF_STOCK",
            "1, 50, LOW",
            "49, 50, LOW",
            "50, 50, NORMAL",
            "125, 50, NORMAL",
            "126, 50, OVERSTOCK",
            "3, 1, OVERSTOCK",
            "1000, 0, NORMAL"
    })
    @DisplayName("없음, 부족, 과잉(안전재고의 2.5배 초과), 정상 순서로 판정한다")
    void decidesStatus(long current, long safety, StockStatus expected) {
        assertThat(StockStatus.of(current, safety)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "OUT_OF_STOCK, true",
            "LOW, true",
            "NORMAL, false",
            "OVERSTOCK, false"
    })
    @DisplayName("없음과 부족은 부족 집계에 포함한다")
    void decidesShortage(StockStatus status, boolean expected) {
        assertThat(status.isShortage()).isEqualTo(expected);
    }
}
