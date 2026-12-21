package com.preber.erpinventory.stock.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class FieldOutboundReasonTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "REPAIR, 수리, false",
            "REPLACEMENT, 교체, false",
            "INSPECTION, 점검, false",
            "OTHER, 기타, true"
    })
    @DisplayName("사유별 한국어 설명과 메모 필수 여부를 제공한다")
    void exposesReasonMetadata(FieldOutboundReason reason, String description, boolean memoRequired) {
        assertThat(reason.getDescription()).isEqualTo(description);
        assertThat(reason.isMemoRequired()).isEqualTo(memoRequired);
    }

    @ParameterizedTest(name = "[{0}]")
    @NullSource
    @ValueSource(strings = {"", "  "})
    @DisplayName("기타 사유에 메모가 없거나 공백이면 FIELD_OUTBOUND_MEMO_REQUIRED다")
    void rejectsMissingMemoForOther(String memo) {
        Throwable thrown = catchThrowable(() -> FieldOutboundReason.OTHER.validateMemo(memo));

        assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.FIELD_OUTBOUND_MEMO_REQUIRED));
    }

    @Test
    @DisplayName("기타 사유는 메모가 있으면 통과하고, 다른 사유는 메모 없이 통과한다")
    void allowsValidMemo() {
        assertThatCode(() -> FieldOutboundReason.OTHER.validateMemo("고객 요청 예비 부품")).doesNotThrowAnyException();
        assertThatCode(() -> FieldOutboundReason.REPAIR.validateMemo(null)).doesNotThrowAnyException();
    }
}
