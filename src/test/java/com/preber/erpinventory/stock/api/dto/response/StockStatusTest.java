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

    @ParameterizedTest(name = "현재고 {0}, 안전재고 {1} -> {2}")
    @CsvSource({
            "0, 10, true",
            "9, 10, true",
            "10, 10, false",
            "0, 0, false",
            "50, 0, false"
    })
    @DisplayName("부족은 현재고가 안전재고 미만일 때다. 현재고 0도 포함하고 안전재고 0이면 부족이 아니다")
    void decidesShortage(long current, long safety, boolean expected) {
        assertThat(StockStatus.isShortage(current, safety)).isEqualTo(expected);
    }
}
