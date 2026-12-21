package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.application.service.SalesOrderStockService;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 판매 주문 재고 반영 내부 API의 요청 검증, 응답 형식, 오류 변환, 역할 검사를 검증한다.
 * 같은 주문의 재시도는 주문 ID로 구분하므로 Idempotency-Key 헤더를 받지 않는다.
 */
@WebMvcTest(SalesOrderStockInternalController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class SalesOrderStockInternalControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String SHIPMENT_URI = "/internal/v1/stock-movements/sales-order-shipments";
    private static final String RECEIPT_URI = "/internal/v1/stock-movements/sales-order-receipts";
    private static final String BODY = """
            {"salesOrderId":31,"orderNumber":"SO-2026-0001","warehouseId":1,"actorUserId":7,"memo":null,
             "lines":[{"lineNumber":1,"itemId":214,"quantity":20},{"lineNumber":2,"itemId":215,"quantity":5}]}
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private SalesOrderStockService salesOrderStockService;

    private MvcTestResult post(String uri, String body, String token) {
        return mvc.post().uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static SalesOrderStockResponse response(long delta) {
        return new SalesOrderStockResponse(31L, "SO-2026-0001", 1L, Instant.parse("2026-12-20T01:00:00Z"),
                List.of(new SalesOrderStockMovementResponse(1, 214L, delta, 120, 120 + delta)));
    }

    private static void assertError(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().doesNotHavePath("$.data");
    }

    @Nested
    @DisplayName("판매 주문 출고")
    class Ship {

        @Test
        @DisplayName("Idempotency-Key 헤더 없이 요청 본문을 서비스에 넘기고 200으로 라인별 재고 변화를 반환한다")
        void returnsShipment() {
            given(salesOrderStockService.ship(any())).willReturn(response(-20));

            MvcTestResult result = post(SHIPMENT_URI, BODY, TOKENS.validToken("HQ_MANAGER"));

            assertThat(result).hasStatus(HttpStatus.OK);
            assertThat(result).bodyJson().extractingPath("$.data.salesOrderId").isEqualTo(31);
            assertThat(result).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
            assertThat(result).bodyJson().extractingPath("$.data.warehouseId").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.appliedAt").isEqualTo("2026-12-20T01:00:00Z");
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].lineNumber").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].itemId").isEqualTo(214);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].deltaQuantity").isEqualTo(-20);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].previousQuantity").isEqualTo(120);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].newQuantity").isEqualTo(100);
            verify(salesOrderStockService).ship(new SalesOrderStockRequest(31L, "SO-2026-0001", 1L, 7L, null, List.of(
                    new SalesOrderStockLineRequest(1, 214L, 20L), new SalesOrderStockLineRequest(2, 215L, 5L))));
        }

        @ParameterizedTest(name = "[{index}]")
        @ValueSource(strings = {
                "{\"salesOrderId\":31,\"orderNumber\":\"SO-2026-0001\",\"warehouseId\":1,\"actorUserId\":7,\"lines\":[]}",
                "{\"orderNumber\":\"SO-2026-0001\",\"warehouseId\":1,\"actorUserId\":7,\"lines\":[{\"lineNumber\":1,\"itemId\":214,\"quantity\":20}]}",
                "{\"salesOrderId\":31,\"orderNumber\":\"SO-2026-0001\",\"warehouseId\":1,\"actorUserId\":7,\"lines\":[{\"lineNumber\":1,\"itemId\":214,\"quantity\":0}]}"
        })
        @DisplayName("본문 규칙을 어기면 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
        void rejectsInvalidBody(String body) {
            assertError(post(SHIPMENT_URI, body, TOKENS.validToken("ADMIN")), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            verifyNoInteractions(salesOrderStockService);
        }

        @Test
        @DisplayName("재고가 부족하면 409 STOCK_INSUFFICIENT와 부족한 라인별 errors를 반환한다")
        void returnsInsufficientErrors() {
            given(salesOrderStockService.ship(any())).willThrow(new InsufficientStockException(List.of(
                    new FieldErrorResponse("lines[1].quantity", "가용 재고 3개보다 많이 출고할 수 없습니다."))));

            MvcTestResult result = post(SHIPMENT_URI, BODY, TOKENS.validToken("ADMIN"));

            assertError(result, HttpStatus.CONFLICT, "STOCK_INSUFFICIENT");
            assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("lines[1].quantity");
            assertThat(result).bodyJson().extractingPath("$.errors[0].reason")
                    .isEqualTo("가용 재고 3개보다 많이 출고할 수 없습니다.");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({
                "SALES_ORDER_LINE_DUPLICATED, 400",
                "STOCK_WAREHOUSE_INACTIVE, 409",
                "SALES_ORDER_STOCK_MISMATCH, 409"
        })
        @DisplayName("서비스 오류를 상태 코드와 오류 코드로 변환한다")
        void convertsServiceErrors(StockErrorCode errorCode, int status) {
            given(salesOrderStockService.ship(any())).willThrow(new StockException(errorCode));

            assertError(post(SHIPMENT_URI, BODY, TOKENS.validToken("ADMIN")), HttpStatus.valueOf(status), errorCode.name());
        }

        @Test
        @DisplayName("창고가 없으면 404 WAREHOUSE_NOT_FOUND다")
        void convertsMissingWarehouse() {
            given(salesOrderStockService.ship(any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

            assertError(post(SHIPMENT_URI, BODY, TOKENS.validToken("ADMIN")), HttpStatus.NOT_FOUND, "WAREHOUSE_NOT_FOUND");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("호출 서비스가 전달한 사용자 토큰이면 모든 역할을 허용한다")
        void allowsAllRoles(String role) {
            given(salesOrderStockService.ship(any())).willReturn(response(-20));

            assertThat(post(SHIPMENT_URI, BODY, TOKENS.validToken(role))).hasStatus(HttpStatus.OK);
        }

        @Test
        @DisplayName("명세에 없는 역할의 토큰은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
        void rejectsUnknownRole() {
            assertError(post(SHIPMENT_URI, BODY, TOKENS.validToken("GUEST")), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            verifyNoInteractions(salesOrderStockService);
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED다")
        void rejectsMissingToken() {
            MvcTestResult result = mvc.post().uri(SHIPMENT_URI)
                    .contentType(MediaType.APPLICATION_JSON).content(BODY).exchange();

            assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
            verifyNoInteractions(salesOrderStockService);
        }
    }

    @Nested
    @DisplayName("판매 주문 입고")
    class Receive {

        private static final String RECEIPT_BODY = """
                {"salesOrderId":31,"orderNumber":"SO-2026-0001","warehouseId":3,"actorUserId":9,"memo":"박스 1개 파손",
                 "lines":[{"lineNumber":1,"itemId":214,"quantity":20}]}
                """;

        @Test
        @DisplayName("도착 메모를 포함한 요청 본문을 서비스에 넘기고 200으로 라인별 재고 변화를 반환한다")
        void returnsReceipt() {
            given(salesOrderStockService.receive(any())).willReturn(response(20));

            MvcTestResult result = post(RECEIPT_URI, RECEIPT_BODY, TOKENS.validToken("BRANCH_STAFF"));

            assertThat(result).hasStatus(HttpStatus.OK);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].deltaQuantity").isEqualTo(20);
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].newQuantity").isEqualTo(140);
            verify(salesOrderStockService).receive(new SalesOrderStockRequest(31L, "SO-2026-0001", 3L, 9L,
                    "박스 1개 파손", List.of(new SalesOrderStockLineRequest(1, 214L, 20L))));
        }

        @Test
        @DisplayName("도착 메모가 500자를 넘으면 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
        void rejectsLongMemo() {
            String body = RECEIPT_BODY.replace("박스 1개 파손", "가".repeat(501));

            MvcTestResult result = post(RECEIPT_URI, body, TOKENS.validToken("BRANCH_MANAGER"));

            assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("memo");
            verifyNoInteractions(salesOrderStockService);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({
                "SALES_ORDER_LINE_DUPLICATED, 400",
                "STOCK_QUANTITY_OUT_OF_RANGE, 400",
                "STOCK_ITEM_NOT_FOUND, 404",
                "STOCK_WAREHOUSE_INACTIVE, 409",
                "SALES_ORDER_STOCK_MISMATCH, 409",
                "ITEM_SERVICE_UNAVAILABLE, 503"
        })
        @DisplayName("서비스 오류를 상태 코드와 오류 코드로 변환한다")
        void convertsServiceErrors(StockErrorCode errorCode, int status) {
            given(salesOrderStockService.receive(any())).willThrow(new StockException(errorCode));

            assertError(post(RECEIPT_URI, RECEIPT_BODY, TOKENS.validToken("ADMIN")),
                    HttpStatus.valueOf(status), errorCode.name());
        }

        @Test
        @DisplayName("명세에 없는 역할의 토큰은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
        void rejectsUnknownRole() {
            assertError(post(RECEIPT_URI, RECEIPT_BODY, TOKENS.validToken("GUEST")), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            verifyNoInteractions(salesOrderStockService);
        }
    }
}
