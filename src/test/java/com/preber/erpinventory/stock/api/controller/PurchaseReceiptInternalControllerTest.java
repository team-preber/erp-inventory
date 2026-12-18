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
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptLineRequest;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.service.PurchaseReceiptService;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * 구매 주문 입고 내부 API의 요청 검증, 응답 형식, 오류 변환, 역할 검사를 검증한다.
 * 같은 주문의 재시도는 주문 ID로 구분하므로 Idempotency-Key 헤더를 받지 않는다.
 */
@WebMvcTest(PurchaseReceiptInternalController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class PurchaseReceiptInternalControllerTest {

    private static final String URI = "/internal/v1/stock-movements/purchase-receipts";
    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String BODY = """
            {"purchaseOrderId":501,"orderNumber":"PO-2026-0001","warehouseId":1,
             "receiptMemo":"1차 입고","lines":[{"lineNumber":1,"itemId":214,"quantity":200}]}
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private PurchaseReceiptService purchaseReceiptService;

    private MvcTestResult post(String body, String token) {
        return mvc.post().uri(URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult get(String uri, String token) {
        return mvc.get().uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange();
    }

    @Test
    @DisplayName("Idempotency-Key 헤더 없이 반영 결과와 라인별 수량 변화를 반환한다")
    void returnsAppliedReceipt() {
        given(purchaseReceiptService.applyPurchaseReceipt(any(), eq(7L))).willReturn(new PurchaseReceiptResponse(
                true, 501L, "PO-2026-0001", 1L, Instant.parse("2026-12-16T01:00:00Z"),
                List.of(new PurchaseReceiptMovementResponse(1, 214L, 200, 12, 212))));

        MvcTestResult result = post(BODY, TOKENS.validToken("7", "HQ_STAFF"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.received").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.purchaseOrderId").isEqualTo(501);
        assertThat(result).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("PO-2026-0001");
        assertThat(result).bodyJson().extractingPath("$.data.warehouseId").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.appliedAt").isEqualTo("2026-12-16T01:00:00Z");
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].lineNumber").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].itemId").isEqualTo(214);
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].deltaQuantity").isEqualTo(200);
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].previousQuantity").isEqualTo(12);
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].newQuantity").isEqualTo(212);
        verify(purchaseReceiptService).applyPurchaseReceipt(new PurchaseReceiptRequest(501L, "PO-2026-0001", 1L,
                "1차 입고", List.of(new PurchaseReceiptLineRequest(1, 214L, 200L))), 7L);
    }

    @Test
    @DisplayName("라인이 없으면 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
    void rejectsEmptyLines() {
        MvcTestResult result = post("""
                {"purchaseOrderId":501,"orderNumber":"PO-2026-0001","warehouseId":1,"lines":[]}
                """, TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        verifyNoInteractions(purchaseReceiptService);
    }

    @Test
    @DisplayName("이미 반영된 주문과 내용이 다르면 409 PURCHASE_RECEIPT_MISMATCH이다")
    void returnsMismatchCode() {
        given(purchaseReceiptService.applyPurchaseReceipt(any(), eq(7L)))
                .willThrow(new StockException(StockErrorCode.PURCHASE_RECEIPT_MISMATCH));

        MvcTestResult result = post(BODY, TOKENS.validToken("7", "ADMIN"));

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PURCHASE_RECEIPT_MISMATCH");
    }

    @Test
    @DisplayName("구버전 요청이 처리자 ID를 보내도 JWT의 사용자 ID를 사용한다")
    void usesAuthenticatedActorInsteadOfBody() {
        given(purchaseReceiptService.applyPurchaseReceipt(any(), eq(8L)))
                .willReturn(new PurchaseReceiptResponse(true, 501L, "PO-2026-0001", 1L,
                        Instant.parse("2026-12-16T01:00:00Z"), List.of()));

        String legacyBody = BODY.replace("\"warehouseId\":1", "\"warehouseId\":1,\"actorUserId\":7");
        MvcTestResult result = post(legacyBody, TOKENS.validToken("8", "HQ_STAFF"));

        assertThat(result).hasStatus(HttpStatus.OK);
        verify(purchaseReceiptService).applyPurchaseReceipt(new PurchaseReceiptRequest(501L, "PO-2026-0001", 1L,
                "1차 입고", List.of(new PurchaseReceiptLineRequest(1, 214L, 200L))), 8L);
    }

    @Test
    @DisplayName("명세에 없는 역할의 토큰은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
    void rejectsTokenWithoutKnownRole() {
        MvcTestResult result = post(BODY, TOKENS.validToken("GUEST"));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(purchaseReceiptService);
    }

    @Test
    @DisplayName("원장이 없어도 404가 아니라 200 received=false이다")
    void returnsOkWhenNotReceived() {
        given(purchaseReceiptService.getPurchaseReceipt(15L)).willReturn(PurchaseReceiptResponse.notReceived(15L));

        MvcTestResult result = get(URI + "/15", TOKENS.validToken("BRANCH_STAFF"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.received").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.purchaseOrderId").isEqualTo(15);
        assertThat(result).bodyJson().extractingPath("$.data.movements").asList().isEmpty();
    }

    @Test
    @DisplayName("입고된 주문은 라인별 수량 변화를 반환한다")
    void returnsReceivedResult() {
        given(purchaseReceiptService.getPurchaseReceipt(501L)).willReturn(new PurchaseReceiptResponse(
                true, 501L, "PO-2026-0001", 1L, Instant.parse("2026-12-16T01:00:00Z"),
                List.of(new PurchaseReceiptMovementResponse(1, 214L, 200, 12, 212))));

        MvcTestResult result = get(URI + "/501", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.received").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.movements[0].newQuantity").isEqualTo(212);
    }

    @Test
    @DisplayName("주문 ID가 양수가 아니면 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
    void rejectsNonPositiveId() {
        MvcTestResult result = get(URI + "/0", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        verifyNoInteractions(purchaseReceiptService);
    }

    @Test
    @DisplayName("조회도 명세에 없는 역할의 토큰은 403 ACCESS_DENIED이다")
    void rejectsGetWithoutKnownRole() {
        MvcTestResult result = get(URI + "/15", TOKENS.validToken("GUEST"));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(purchaseReceiptService);
    }
}
