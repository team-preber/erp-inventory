package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.CurrentStockSearchRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentType;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.CurrentStockResponse;
import com.preber.erpinventory.stock.api.dto.response.ItemStockResponse;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.service.StockAdjustmentService;
import com.preber.erpinventory.stock.application.service.StockService;
import com.preber.erpinventory.stock.domain.model.StockAdjustmentReason;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고 API의 요청 바인딩, 입력 검증, 응답 형식과 오류 변환을 검증한다.
 * 역할별 접근은 StockControllerAuthorizationTest가 맡고, 여기서는 모든 API를 허용하는 ADMIN 토큰으로 요청한다.
 */
@WebMvcTest(StockController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class StockControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String ADMIN_TOKEN = TOKENS.validToken("ADMIN");
    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final String ADJUSTMENT_URI = "/api/v1/stocks/adjustments";
    private static final String ADJUSTMENT_BODY = """
            {"itemId": 214, "warehouseId": 1, "adjustmentType": "INCREASE", "quantity": 50,
             "reason": "MISSING_RECEIPT", "memo": "입고 누락분 보정", "version": 3}
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private StockService stockService;

    @MockitoBean
    private StockAdjustmentService stockAdjustmentService;

    private static StockSummaryResponse summary() {
        return new StockSummaryResponse(1001L, 214L, "ENG-OIL-0W20", "엔진오일 0W-20", 1L, "서울 창고", 245, 50,
                StockStatus.NORMAL, Instant.parse("2026-12-07T01:30:00Z"));
    }

    private static MockMvcRequestBuilder authorized(MockMvcRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + ADMIN_TOKEN);
    }

    private MvcTestResult get(String uri) {
        return authorized(mvc.get().uri(uri)).exchange();
    }

    private MvcTestResult adjust(String idempotencyKey, String body) {
        MockMvcRequestBuilder request = authorized(mvc.post().uri(ADJUSTMENT_URI))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return request.exchange();
    }

    private static void assertError(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status.value());
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().doesNotHavePath("$.data");
    }

    private static void assertInvalidFields(MvcTestResult result, List<String> fields) {
        assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray()
                .containsExactlyInAnyOrderElementsOf(fields);
    }

    @Nested
    @DisplayName("재고 목록 조회")
    class GetStocks {

        @Test
        @DisplayName("검색 조건과 인증 사용자를 서비스에 넘기고 두 번째 페이지 응답을 반환한다")
        void bindsConditionsAndReturnsSecondPage() {
            given(stockService.getStocks(any(), any())).willReturn(PageResponse.from(
                    new PageImpl<>(List.of(summary()), PageRequest.of(1, 20), 21)));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stocks")
                    .param("keyword", "  엔진  ")
                    .param("warehouseIds", "1", "2")
                    .param("status", "NORMAL")
                    .param("page", "1")
                    .param("size", "20")
                    .param("sort", "shortagePriority,desc"))
                    .exchange();

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content[0].itemName").isEqualTo("엔진오일 0W-20");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].status").isEqualTo("NORMAL");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].lastAdjustedAt")
                    .isEqualTo("2026-12-07T01:30:00Z");
            assertThat(result).bodyJson().extractingPath("$.data.page").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.size").isEqualTo(20);
            assertThat(result).bodyJson().extractingPath("$.data.totalElements").isEqualTo(21);
            assertThat(result).bodyJson().extractingPath("$.data.totalPages").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.hasNext").isEqualTo(false);
            verify(stockService).getStocks(new StockSearchRequest("엔진", List.of(1L, 2L), StockStatus.NORMAL, 1, 20,
                    "shortagePriority,desc"), ADMIN);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = Role.class, names = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("토큰의 지점 역할과 소속 창고를 서비스에 넘긴다")
        void passesBranchWarehouse(Role role) {
            given(stockService.getStocks(any(), any())).willReturn(PageResponse.from(
                    new PageImpl<>(List.of(), PageRequest.of(0, 20), 0)));

            MvcTestResult result = mvc.get().uri("/api/v1/stocks")
                    .with(jwt()
                            .jwt(token -> token.subject("9").claim("role", role.name()).claim("warehouseId", 20))
                            .authorities(new SimpleGrantedAuthority("ROLE_" + role.name())))
                    .exchange();

            assertThat(result).hasStatusOk();
            verify(stockService).getStocks(any(), eq(new AuthenticatedUser(9L, role, 20L)));
        }

        @Test
        @DisplayName("재고 역할이 두 개 담긴 토큰은 403 ACCESS_DENIED로 거부한다")
        void rejectsTokenWithMultipleInventoryRoles() {
            MvcTestResult result = mvc.get().uri("/api/v1/stocks")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("ADMIN BRANCH_STAFF"))
                    .exchange();

            assertError(result, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            verifyNoInteractions(stockService);
        }

        @ParameterizedTest(name = "{0}={1}")
        @CsvSource({
                "size, 51, size",
                "size, 0, size",
                "page, -1, page",
                "status, UNKNOWN, status",
                "warehouseIds, 0, 'warehouseIds[0]'"
        })
        @DisplayName("검색 조건이 범위를 벗어나면 400 INVALID_INPUT_VALUE이고 서비스를 호출하지 않는다")
        void rejectsInvalidCondition(String name, String value, String field) {
            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stocks").param(name, value)).exchange();

            assertInvalidFields(result, List.of(field));
            verifyNoInteractions(stockService);
        }

        @Test
        @DisplayName("검색어가 앞뒤 공백 제외 50자를 넘으면 400이다")
        void rejectsLongKeyword() {
            MvcTestResult result = authorized(mvc.get().uri("/api/v1/stocks").param("keyword", "가".repeat(51)))
                    .exchange();

            assertInvalidFields(result, List.of("keyword"));
        }
    }

    @Test
    @DisplayName("재고 현황을 200으로 반환한다")
    void getOverview() {
        given(stockService.getOverview(ADMIN)).willReturn(new StockOverviewResponse(1284, 37, 12, 18));

        MvcTestResult result = get("/api/v1/stocks/overview");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.totalSkuCount").isEqualTo(1284);
        assertThat(result).bodyJson().extractingPath("$.data.recentAdjustmentCount").isEqualTo(18);
    }

    @Nested
    @DisplayName("부품별 재고 상세 조회")
    class GetItemStock {

        @Test
        @DisplayName("부품별 재고 상세를 200으로 반환한다")
        void returnsDetail() {
            given(stockService.getItemStock(214L, ADMIN)).willReturn(new ItemStockResponse(214L, "ENG-OIL",
                    "엔진오일", false, List.of("엔진", "오일"), 0, 0, List.of(), List.of()));

            MvcTestResult result = get("/api/v1/stocks/items/214");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.itemActive").isEqualTo(false);
            assertThat(result).bodyJson().extractingPath("$.data.warehouses").asArray().isEmpty();
        }

        @Test
        @DisplayName("부품 ID가 양수가 아니면 400이다")
        void rejectsNonPositiveId() {
            assertError(get("/api/v1/stocks/items/0"), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            verifyNoInteractions(stockService);
        }

        @Test
        @DisplayName("부품이 없으면 404 STOCK_ITEM_NOT_FOUND, Item 서비스 장애면 503 ITEM_SERVICE_UNAVAILABLE이다")
        void convertsServiceErrors() {
            given(stockService.getItemStock(eq(214L), any()))
                    .willThrow(new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND));
            given(stockService.getItemStock(eq(215L), any()))
                    .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));

            assertError(get("/api/v1/stocks/items/214"), HttpStatus.NOT_FOUND, "STOCK_ITEM_NOT_FOUND");
            assertError(get("/api/v1/stocks/items/215"), HttpStatus.SERVICE_UNAVAILABLE, "ITEM_SERVICE_UNAVAILABLE");
        }
    }

    @Nested
    @DisplayName("재고 조정")
    class Adjust {

        @Test
        @DisplayName("요청 본문, Idempotency-Key, 인증 사용자를 서비스에 넘기고 201로 재고 요약을 반환한다")
        void returnsCreated() {
            given(stockAdjustmentService.adjust(any(), anyString(), any())).willReturn(summary());

            MvcTestResult result = adjust("adj-001", ADJUSTMENT_BODY);

            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(201);
            assertThat(result).bodyJson().extractingPath("$.data.currentQuantity").isEqualTo(245);
            verify(stockAdjustmentService).adjust(new StockAdjustmentRequest(214L, 1L, StockAdjustmentType.INCREASE,
                    50L, StockAdjustmentReason.MISSING_RECEIPT, "입고 누락분 보정", 3L), "adj-001", ADMIN);
        }

        @Test
        @DisplayName("Idempotency-Key가 없으면 400이고 서비스를 호출하지 않는다")
        void rejectsMissingKey() {
            assertError(adjust(null, ADJUSTMENT_BODY), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            verifyNoInteractions(stockAdjustmentService);
        }

        @ParameterizedTest(name = "[{index}]")
        @ValueSource(strings = {"   ", "1234567890123456789012345678901234567890123456789012345678901234567890"
                + "12345678901234567890123456789012345678901234567890X"})
        @DisplayName("Idempotency-Key가 공백이거나 120자를 넘으면 400이다")
        void rejectsInvalidKey(String key) {
            assertError(adjust(key, ADJUSTMENT_BODY), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            verifyNoInteractions(stockAdjustmentService);
        }

        @Test
        @DisplayName("필수 값이 없으면 필드별 400이다")
        void rejectsMissingFields() {
            assertInvalidFields(adjust("adj-001", "{}"),
                    List.of("itemId", "warehouseId", "adjustmentType", "quantity", "reason"));
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
                "수량 상한 초과|{\"itemId\":1,\"warehouseId\":1,\"adjustmentType\":\"SET\",\"quantity\":1000001,\"reason\":\"DAMAGE\"}|quantity",
                "음수 버전|{\"itemId\":1,\"warehouseId\":1,\"adjustmentType\":\"SET\",\"quantity\":0,\"reason\":\"DAMAGE\",\"version\":-1}|version"
        })
        @DisplayName("수량 상한, 버전 규칙을 어기면 400이다")
        void rejectsInvalidBody(String name, String body, String field) {
            assertInvalidFields(adjust("adj-001", body), List.of(field));
            verifyNoInteractions(stockAdjustmentService);
        }

        @Test
        @DisplayName("SET은 수량 0을 허용한다")
        void allowsZeroForSet() {
            given(stockAdjustmentService.adjust(any(), anyString(), any())).willReturn(summary());

            MvcTestResult result = adjust("adj-001", """
                    {"itemId":1,"warehouseId":1,"adjustmentType":"SET","quantity":0,"reason":"STOCKTAKE","version":null}
                    """);

            assertThat(result).hasStatus(HttpStatus.CREATED);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({
                "STOCK_VERSION_CONFLICT, 409",
                "IDEMPOTENCY_KEY_REUSED, 409",
                "STOCK_BELOW_RESERVED, 409",
                "STOCK_ADJUSTMENT_NO_CHANGE, 409",
                "STOCK_QUANTITY_OUT_OF_RANGE, 400",
                "ITEM_SERVICE_UNAVAILABLE, 503"
        })
        @DisplayName("서비스 오류를 상태 코드와 오류 코드로 변환한다")
        void convertsServiceErrors(StockErrorCode errorCode, int status) {
            given(stockAdjustmentService.adjust(any(), anyString(), any())).willThrow(new StockException(errorCode));

            assertError(adjust("adj-001", ADJUSTMENT_BODY), HttpStatus.valueOf(status), errorCode.name());
        }
    }

    @Test
    @DisplayName("쿼리 파라미터가 아닌 JWT에서 읽은 사용자 정보를 서비스에 넘긴다")
    void passesUserFromAuthentication() {
        given(stockService.getOverview(any())).willReturn(new StockOverviewResponse(0, 0, 0, 0));

        MvcTestResult result = mvc.get().uri("/api/v1/stocks/overview")
                .param("userId", "99")
                .param("role", "ADMIN")
                .param("warehouseId", "20")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("42", "HQ_STAFF"))
                .exchange();

        assertThat(result).hasStatusOk();
        verify(stockService).getOverview(new AuthenticatedUser(42L, Role.HQ_STAFF, null));
    }

    @Nested
    @DisplayName("부품, 창고 현재고 조회")
    class GetCurrentStock {

        @Test
        @DisplayName("부품 ID와 창고 ID를 넘기고 현재고와 버전을 200으로 반환한다")
        void returnsQuantityAndVersion() {
            given(stockService.getCurrentStock(new CurrentStockSearchRequest(214L, 1L), ADMIN))
                    .willReturn(new CurrentStockResponse(195, 3L));

            MvcTestResult result = get("/api/v1/stocks/current-quantity?itemId=214&warehouseId=1");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.currentQuantity").isEqualTo(195);
            assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(3);
        }

        @Test
        @DisplayName("재고 행이 없으면 version 키를 null로 반환한다")
        void returnsNullVersion() {
            given(stockService.getCurrentStock(any(), any())).willReturn(new CurrentStockResponse(0, null));

            MvcTestResult result = get("/api/v1/stocks/current-quantity?itemId=214&warehouseId=1");

            assertThat(result).bodyJson().hasPath("$.data.version");
            assertThat(result).bodyJson().extractingPath("$.data.version").isNull();
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
                "itemId=214|warehouseId",
                "warehouseId=1|itemId",
                "itemId=0&warehouseId=1|itemId",
                "itemId=214&warehouseId=-1|warehouseId"
        })
        @DisplayName("부품 ID나 창고 ID가 없거나 양수가 아니면 400이다")
        void rejectsInvalidIds(String query, String field) {
            assertInvalidFields(get("/api/v1/stocks/current-quantity?" + query), List.of(field));
            verifyNoInteractions(stockService);
        }

        @Test
        @DisplayName("창고가 없거나 범위 밖이면 404 WAREHOUSE_NOT_FOUND다")
        void convertsWarehouseNotFound() {
            given(stockService.getCurrentStock(any(), any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

            assertError(get("/api/v1/stocks/current-quantity?itemId=214&warehouseId=999"), HttpStatus.NOT_FOUND,
                    "WAREHOUSE_NOT_FOUND");
        }
    }
}
