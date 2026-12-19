package com.preber.erpinventory.stock.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class FieldOutboundRequestTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    private static FieldOutboundLineRequest line(Long itemId, Long quantity) {
        return new FieldOutboundLineRequest(itemId, quantity, StockInputMethod.BARCODE_SCAN);
    }

    private static FieldOutboundRequest request(FieldOutboundReason reason, String memo,
                                                List<FieldOutboundLineRequest> lines) {
        return new FieldOutboundRequest(reason, memo, lines);
    }

    private static List<String> invalidFields(FieldOutboundRequest request) {
        Set<ConstraintViolation<FieldOutboundRequest>> violations = validator.validate(request);
        return violations.stream().map(violation -> violation.getPropertyPath().toString()).toList();
    }

    @Nested
    @DisplayName("형식 검증")
    class BeanValidation {

        @Test
        @DisplayName("사유와 1~100개 품목이 있으면 통과한다")
        void acceptsValidRequest() {
            List<FieldOutboundLineRequest> lines = LongStream.rangeClosed(1, 100).mapToObj(id -> line(id, 1L)).toList();

            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, null, lines))).isEmpty();
            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, "가".repeat(200),
                    List.of(line(1L, 1_000_000L))))).isEmpty();
        }

        @Test
        @DisplayName("사유와 품목이 없으면 각 필드 오류다")
        void rejectsMissingReasonAndLines() {
            assertThat(invalidFields(request(null, null, null))).containsExactlyInAnyOrder("reason", "lines");
            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, null, List.of()))).containsExactly("lines");
        }

        @Test
        @DisplayName("품목이 100개를 넘거나 메모가 200자를 넘으면 오류다")
        void rejectsTooManyLinesAndLongMemo() {
            List<FieldOutboundLineRequest> lines = LongStream.rangeClosed(1, 101).mapToObj(id -> line(id, 1L)).toList();

            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, null, lines))).containsExactly("lines");
            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, "가".repeat(201), List.of(line(1L, 1L)))))
                    .containsExactly("memo");
        }

        @Test
        @DisplayName("품목의 부품, 수량, 등록 방식 규칙을 어기면 품목 순번이 붙은 필드 오류다")
        void rejectsInvalidLines() {
            List<FieldOutboundLineRequest> lines = new ArrayList<>(Arrays.asList(
                    new FieldOutboundLineRequest(null, null, null),
                    line(0L, 0L),
                    line(1L, 1_000_001L),
                    null));

            assertThat(invalidFields(request(FieldOutboundReason.REPAIR, null, lines))).containsExactlyInAnyOrder(
                    "lines[0].itemId", "lines[0].quantity", "lines[0].inputMethod",
                    "lines[1].itemId", "lines[1].quantity",
                    "lines[2].quantity",
                    "lines[3].<list element>");
        }
    }

    @Nested
    @DisplayName("업무 규칙 검증")
    class Validate {

        @Test
        @DisplayName("기타 사유의 메모가 공백이면 FIELD_OUTBOUND_MEMO_REQUIRED다")
        void rejectsBlankMemoForOther() {
            Throwable thrown = catchThrowable(() ->
                    request(FieldOutboundReason.OTHER, "  ", List.of(line(1L, 1L))).validate());

            assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                    assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.FIELD_OUTBOUND_MEMO_REQUIRED));
        }

        @Test
        @DisplayName("같은 부품이 여러 줄에 있으면 FIELD_OUTBOUND_ITEM_DUPLICATED다")
        void rejectsDuplicatedItem() {
            Throwable thrown = catchThrowable(() -> request(FieldOutboundReason.REPAIR, null, List.of(
                    line(1L, 1L), line(2L, 1L), new FieldOutboundLineRequest(1L, 3L, StockInputMethod.MANUAL))).validate());

            assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                    assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.FIELD_OUTBOUND_ITEM_DUPLICATED));
        }

        @Test
        @DisplayName("서로 다른 부품과 메모가 있는 기타 사유는 통과한다")
        void acceptsValidRequest() {
            assertThatCode(() -> request(FieldOutboundReason.OTHER, "예비 부품", List.of(line(1L, 1L), line(2L, 2L)))
                    .validate()).doesNotThrowAnyException();
        }
    }
}
