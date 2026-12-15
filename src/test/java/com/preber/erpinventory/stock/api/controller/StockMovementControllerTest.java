package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockMovementSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.StockMovementSummaryResponse;
import com.preber.erpinventory.stock.application.service.StockMovementService;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고 이력 API의 요청 바인딩, 입력 검증, 응답 형식과 오류 변환을 검증한다.
 * 역할별 접근은 StockMovementControllerAuthorizationTest가 맡고, 여기서는 ADMIN 토큰으로 요청한다.
 */
@WebMvcTest(StockMovementController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class StockMovementControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String ADMIN_TOKEN = TOKENS.validToken("ADMIN");
    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private StockMovementService stockMovementService;

    private static MockMvcRequestBuilder authorized(MockMvcRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + ADMIN_TOKEN);
    }

    private static StockMovementResponse fieldOutbound(Long unitPrice, Long totalAmount) {
        return new StockMovementResponse(403L, "BRK-PAD", "브레이크 패드", "SET", "서울 창고",
                StockMovementResponseType.FIELD_OUTBOUND, -1, StockReferenceType.FIELD_OUTBOUND, null, "WO-1207-0103",
                "REPAIR", null, null, null, Instant.parse("2026-12-07T01:42:00Z"), StockInputMethod.BARCODE_SCAN,
                unitPrice, totalAmount);
    }

    private static void assertError(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().doesNotHavePath("$.data");
    }

    private static void assertInvalidFields(MvcTestResult result, List<String> fields) {
        assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray()
                .containsExactlyInAnyOrderElementsOf(fields);
    }

    @Nested
    @DisplayName("재고 이력 목록 조회")
    class GetMovements {

        @Test
        @DisplayName("검색 조건과 인증 사용자를 서비스에 넘기고 페이지 응답을 200으로 반환한다")
        void bindsConditionsAndReturnsPage() {
            given(stockMovementService.getMovements(any(), any())).willReturn(PageResponse.from(new PageImpl<>(
                    List.of(new StockMovementSummaryResponse(402L, "ENG-OIL", "엔진오일", "서울 창고",
                            StockMovementResponseType.OUTBOUND, -20, "SO-0412-0001",
                            Instant.parse("2026-04-19T05:30:02Z"), 8L)),
                    PageRequest.of(0, 20), 1)));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements")
                    .param("keyword", " 엔진 ")
                    .param("itemId", "214")
                    .param("warehouseId", "1")
                    .param("warehouseType", "HQ")
                    .param("movementTypes", "OUTBOUND", "ADJUST")
                    .param("startDate", "2026-04-01")
                    .param("endDate", "2026-04-30")
                    .param("page", "0")
                    .param("size", "20")
                    .param("sort", "createdAt,desc"))
                    .exchange();

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content[0].movementType").isEqualTo("OUTBOUND");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].dayMovementCount").isEqualTo(8);
            verify(stockMovementService).getMovements(new StockMovementSearchRequest("엔진", 214L, 1L, WarehouseType.HQ,
                    List.of(StockMovementResponseType.OUTBOUND, StockMovementResponseType.ADJUST),
                    LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30), 0, 20, "createdAt,desc"), ADMIN);
        }

        @ParameterizedTest(name = "검색어 [{0}]")
        @ValueSource(strings = {"", "  \t  "})
        @DisplayName("빈 검색어와 공백만 있는 검색어는 null로 전달한다")
        void bindsBlankKeywordAsNull(String keyword) {
            given(stockMovementService.getMovements(any(), any())).willReturn(PageResponse.from(
                    new PageImpl<>(List.of(), PageRequest.of(0, 10), 0)));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements")
                    .param("keyword", keyword)).exchange();

            assertThat(result).hasStatusOk();
            verify(stockMovementService).getMovements(new StockMovementSearchRequest(
                    null, null, null, null, null, null, null, null, null, null), ADMIN);
        }

        @ParameterizedTest(name = "{0}={1}")
        @CsvSource({
                "movementTypes, TRANSFER, movementTypes",
                "warehouseType, CENTER, warehouseType",
                "itemId, 0, itemId",
                "size, 51, size",
                "startDate, 2026-13-01, startDate"
        })
        @DisplayName("허용하지 않는 값은 400이다")
        void rejectsInvalidValues(String name, String value, String field) {
            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements").param(name, value)).exchange();

            assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains(field);
            verifyNoInteractions(stockMovementService);
        }

        @Test
        @DisplayName("지점 역할이 창고 유형을 지정해 서비스가 거부하면 400 WAREHOUSE_TYPE_FILTER_NOT_ALLOWED다")
        void convertsWarehouseTypeError() {
            given(stockMovementService.getMovements(any(), any()))
                    .willThrow(new StockException(StockErrorCode.WAREHOUSE_TYPE_FILTER_NOT_ALLOWED));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements")
                    .param("warehouseType", "BRANCH")).exchange();

            assertError(result, HttpStatus.BAD_REQUEST, "WAREHOUSE_TYPE_FILTER_NOT_ALLOWED");
        }
    }

    @Nested
    @DisplayName("재고 이력 상세 조회")
    class GetMovement {

        @ParameterizedTest(name = "{0}원")
        @ValueSource(ints = {38_500, 0})
        @DisplayName("금액 조회 권한이면 0원을 포함해 단가와 금액을 반환한다")
        void includesAmount(int amount) {
            given(stockMovementService.getMovement(403L, ADMIN))
                    .willReturn(fieldOutbound((long) amount, (long) amount));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements/403")).exchange();

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.unitPrice").isEqualTo(amount);
            assertThat(result).bodyJson().extractingPath("$.data.totalAmount").isEqualTo(amount);
            assertThat(result).bodyJson().extractingPath("$.data.referenceId").isNull();
            assertThat(result).bodyJson().extractingPath("$.data.inputMethod").isEqualTo("BARCODE_SCAN");
        }

        @Test
        @DisplayName("금액 조회 권한이 있어도 단가가 없으면 금액 키를 생략한다")
        void omitsAmountKeysWhenPriceIsMissing() {
            given(stockMovementService.getMovement(403L, ADMIN))
                    .willReturn(fieldOutbound(null, null));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stock-movements/403")).exchange();

            assertThat(result).bodyJson().doesNotHavePath("$.data.unitPrice");
            assertThat(result).bodyJson().doesNotHavePath("$.data.totalAmount");
        }

        @Test
        @DisplayName("BRANCH_STAFF 응답에는 금액 키가 없다")
        void omitsAmountKeysForBranchStaff() {
            AuthenticatedUser branchStaff = new AuthenticatedUser(1L, Role.BRANCH_STAFF, null);
            given(stockMovementService.getMovement(403L, branchStaff)).willReturn(fieldOutbound(null, null));

            MvcTestResult result = mvc.get().uri("/api/v1/stock-movements/403")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken(Role.BRANCH_STAFF.name()))
                    .exchange();

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().doesNotHavePath("$.data.unitPrice");
            assertThat(result).bodyJson().doesNotHavePath("$.data.totalAmount");
            assertThat(result).bodyJson().hasPath("$.data.referenceId");
        }

        @Test
        @DisplayName("이력 ID가 양수가 아니면 400, 없거나 범위 밖이면 404 STOCK_MOVEMENT_NOT_FOUND다")
        void rejectsInvalidOrMissing() {
            given(stockMovementService.getMovement(eq(999L), any()))
                    .willThrow(new StockException(StockErrorCode.STOCK_MOVEMENT_NOT_FOUND));

            assertError(authorized(mvc.get().uri("/api/v1/stock-movements/0")).exchange(),
                    HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            assertError(authorized(mvc.get().uri("/api/v1/stock-movements/999")).exchange(),
                    HttpStatus.NOT_FOUND, "STOCK_MOVEMENT_NOT_FOUND");
        }
    }
}
