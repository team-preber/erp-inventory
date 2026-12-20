package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.stock.application.service.FieldOutboundService;
import com.preber.erpinventory.stock.application.service.StockAdjustmentService;
import com.preber.erpinventory.stock.application.service.StockItemOptionService;
import com.preber.erpinventory.stock.application.service.StockService;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고 API의 인증과 역할별 접근을 검증한다.
 * 테스트 키쌍으로 실제 서명한 JWT를 보내 서명, issuer, audience 검증까지 실제 설정으로 확인한다.
 */
@WebMvcTest(StockController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class StockControllerAuthorizationTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();

    private static final Set<String> ALL = Set.of("ADMIN", "HQ_MANAGER", "HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF");
    private static final Set<String> MANAGER = Set.of("ADMIN", "HQ_MANAGER");
    private static final Set<String> BRANCH = Set.of("BRANCH_MANAGER", "BRANCH_STAFF");

    private static final String ADJUSTMENT_BODY = """
            {"itemId": 214, "warehouseId": 1, "adjustmentType": "INCREASE", "quantity": 50,
             "reason": "MISSING_RECEIPT", "memo": null, "version": 3}
            """;

    private static final String FIELD_OUTBOUND_BODY = """
            {"reason": "REPAIR", "memo": null,
             "lines": [{"itemId": 214, "quantity": 2, "inputMethod": "BARCODE_SCAN"}]}
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private StockService stockService;

    @MockitoBean
    private StockAdjustmentService stockAdjustmentService;

    @MockitoBean
    private FieldOutboundService fieldOutboundService;

    @MockitoBean
    private StockItemOptionService stockItemOptionService;

    /** 명세의 API별 허용 권한. 요청은 검증을 통과하는 값이라 권한 검사 결과만 응답에 드러난다. */
    private record Endpoint(String name, HttpMethod method, String uri, String body, Set<String> allowedRoles) {

        @Override
        public String toString() {
            return name;
        }
    }

    private static final Endpoint[] ENDPOINTS = {
            new Endpoint("IV-01 재고 목록 조회", HttpMethod.GET, "/api/v1/stocks", null, ALL),
            new Endpoint("IV-02 재고 현황 조회", HttpMethod.GET, "/api/v1/stocks/overview", null, ALL),
            new Endpoint("IV-03 부품별 재고 상세 조회", HttpMethod.GET, "/api/v1/stocks/items/214", null, ALL),
            new Endpoint("IV-04 부품, 창고 현재고 조회", HttpMethod.GET,
                    "/api/v1/stocks/current-quantity?itemId=214&warehouseId=1", null, ALL),
            new Endpoint("IV-05 재고 조정", HttpMethod.POST, "/api/v1/stocks/adjustments", ADJUSTMENT_BODY, MANAGER),
            new Endpoint("IV-10 현장 출고 등록", HttpMethod.POST, "/api/v1/stocks/field-outbounds", FIELD_OUTBOUND_BODY, BRANCH),
            new Endpoint("창고별 부품 선택 목록", HttpMethod.GET,
                    "/api/v1/stocks/item-options?warehouseId=1", null, ALL),
    };

    static Stream<Arguments> endpointsAndRoles() {
        return Arrays.stream(ENDPOINTS).flatMap(endpoint -> ALL.stream().sorted()
                .map(role -> Arguments.of(endpoint, role, endpoint.allowedRoles().contains(role))));
    }

    private MvcTestResult call(Endpoint endpoint, String token) {
        MockMvcRequestBuilder request = mvc.method(endpoint.method()).uri(endpoint.uri());
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (endpoint.body() != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(endpoint.body()).header("Idempotency-Key", "adj-001");
        }
        return request.exchange();
    }

    @ParameterizedTest(name = "{0} / {1} / 허용 {2}")
    @MethodSource("endpointsAndRoles")
    @DisplayName("허용 권한에 있는 역할은 성공하고, 없는 역할은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
    void allowsOnlySpecifiedRoles(Endpoint endpoint, String role, boolean allowed) {
        MvcTestResult result = call(endpoint, TOKENS.validToken(role));

        if (allowed) {
            assertThat(result.getResponse().getStatus()).isIn(200, 201);
            return;
        }
        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(stockService, stockAdjustmentService, fieldOutboundService, stockItemOptionService);
    }

    @Test
    @DisplayName("명세에 없는 역할은 403이다")
    void rejectsUnknownRole() {
        MvcTestResult result = call(ENDPOINTS[0], TOKENS.validToken("GUEST"));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        verifyNoInteractions(stockService);
    }

    @Test
    @DisplayName("토큰이 없으면 401 UNAUTHORIZED다")
    void rejectsMissingToken() {
        MvcTestResult result = call(ENDPOINTS[4], null);

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("UNAUTHORIZED");
        verifyNoInteractions(stockAdjustmentService);
    }

    @Test
    @DisplayName("서비스가 모르는 키로 서명한 토큰은 401이다")
    void rejectsForgedToken() {
        MvcTestResult result = call(ENDPOINTS[0], TestTokenFactory.fromRandomKeys().validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
