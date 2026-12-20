package com.preber.erpinventory.stock.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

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
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SalesOrderStockRequestTest {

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

    private static SalesOrderStockLineRequest line(Integer lineNumber, Long itemId, Long quantity) {
        return new SalesOrderStockLineRequest(lineNumber, itemId, quantity);
    }

    private static SalesOrderStockRequest request(String memo, List<SalesOrderStockLineRequest> lines) {
        return new SalesOrderStockRequest(31L, "SO-2026-0001", 1L, 7L, memo, lines);
    }

    private static List<String> invalidFields(SalesOrderStockRequest request) {
        Set<ConstraintViolation<SalesOrderStockRequest>> violations = validator.validate(request);
        return violations.stream().map(violation -> violation.getPropertyPath().toString()).toList();
    }

    @Nested
    @DisplayName("형식 검증")
    class BeanValidation {

        @Test
        @DisplayName("필수 값과 1~100개 라인이 있으면 통과하고, 메모는 없어도 된다")
        void acceptsValidRequest() {
            List<SalesOrderStockLineRequest> lines = IntStream.rangeClosed(1, 100)
                    .mapToObj(number -> line(number, (long) number, 1L))
                    .toList();

            assertThat(invalidFields(request(null, lines))).isEmpty();
            assertThat(invalidFields(request("가".repeat(500), List.of(line(1, 1L, 1L))))).isEmpty();
        }

        @Test
        @DisplayName("주문 ID, 주문 번호, 창고, 처리자, 라인이 없으면 각 필드 오류다")
        void rejectsMissingFields() {
            SalesOrderStockRequest empty = new SalesOrderStockRequest(null, " ", null, null, null, null);

            assertThat(invalidFields(empty)).containsExactlyInAnyOrder(
                    "salesOrderId", "orderNumber", "warehouseId", "actorUserId", "lines");
        }

        @Test
        @DisplayName("ID가 양수가 아니거나 주문 번호가 50자, 메모가 500자, 라인이 100개를 넘으면 오류다")
        void rejectsOutOfRange() {
            SalesOrderStockRequest invalid = new SalesOrderStockRequest(0L, "S".repeat(51), -1L, 0L, "가".repeat(501),
                    IntStream.rangeClosed(1, 101).mapToObj(number -> line(number, (long) number, 1L)).toList());

            assertThat(invalidFields(invalid)).containsExactlyInAnyOrder(
                    "salesOrderId", "orderNumber", "warehouseId", "actorUserId", "memo", "lines");
            assertThat(invalidFields(request(null, List.of()))).containsExactly("lines");
        }

        @Test
        @DisplayName("라인의 라인 번호, 부품, 수량 규칙을 어기면 라인 순번이 붙은 필드 오류다")
        void rejectsInvalidLines() {
            List<SalesOrderStockLineRequest> lines = new ArrayList<>(Arrays.asList(
                    line(null, null, null),
                    line(0, 0L, 0L),
                    null));

            assertThat(invalidFields(request(null, lines))).containsExactlyInAnyOrder(
                    "lines[0].lineNumber", "lines[0].itemId", "lines[0].quantity",
                    "lines[1].lineNumber", "lines[1].itemId", "lines[1].quantity",
                    "lines[2].<list element>");
        }
    }

    @Nested
    @DisplayName("라인 중복 검증")
    class ValidateDistinctLines {

        @Test
        @DisplayName("라인 번호나 부품이 중복되면 SALES_ORDER_LINE_DUPLICATED다")
        void rejectsDuplicates() {
            List<List<SalesOrderStockLineRequest>> duplicated = List.of(
                    List.of(line(1, 1L, 1L), line(1, 2L, 1L)),
                    List.of(line(1, 1L, 1L), line(2, 1L, 3L)));

            for (List<SalesOrderStockLineRequest> lines : duplicated) {
                Throwable thrown = catchThrowable(() -> request(null, lines).validateDistinctLines());

                assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.SALES_ORDER_LINE_DUPLICATED));
            }
        }

        @Test
        @DisplayName("라인 번호와 부품이 모두 다르면 통과한다")
        void acceptsDistinctLines() {
            assertThatCode(() -> request(null, List.of(line(1, 1L, 1L), line(2, 2L, 5L))).validateDistinctLines())
                    .doesNotThrowAnyException();
        }
    }
}
