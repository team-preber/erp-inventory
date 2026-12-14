package com.preber.erpinventory.stock.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.DisplayName;

class StockMovementResponseTypeTest {

    @ParameterizedTest(name = "{0} + {1} + {2} -> {3}")
    @CsvSource({
            "INBOUND, PURCHASE_ORDER, 200, INBOUND",
            "INBOUND, SALES_ORDER, 20, INBOUND",
            "OUTBOUND, SALES_ORDER, -20, OUTBOUND",
            "OUTBOUND, FIELD_OUTBOUND, -1, FIELD_OUTBOUND",
            "ADJUST, MANUAL_ADJUSTMENT, -5, ADJUST",
            "TRANSFER, TRANSFER, 10, INBOUND",
            "TRANSFER, TRANSFER, -10, OUTBOUND"
    })
    @DisplayName("원장의 변동 유형, 원천 유형, 증감 부호로 화면 유형을 계산한다")
    void mapsLedgerToResponseType(StockMovementType movementType, StockReferenceType referenceType, long delta,
                                  StockMovementResponseType expected) {
        assertThat(StockMovementResponseType.of(movementType, referenceType, delta)).isEqualTo(expected);
    }
}
