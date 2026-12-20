package com.preber.erpinventory.dashboard.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import com.preber.erpinventory.dashboard.api.dto.response.BranchFieldOutboundDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.BranchLowStockDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundKpiResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundMovementResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundSummaryResponse;
import com.preber.erpinventory.dashboard.api.dto.response.LowStockItemResponse;
import com.preber.erpinventory.dashboard.application.service.BranchFieldOutboundDashboardService;
import com.preber.erpinventory.dashboard.application.service.BranchLowStockDashboardService;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 지점 대시보드 API(현장 출고 내역, 부족 재고)의 역할별 접근, 요청 바인딩, 응답 형식과 오류 변환을 검증한다.
 * 역할 검사는 테스트 키쌍으로 실제 서명한 JWT로 확인한다.
 */
@WebMvcTest(BranchDashboardController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class BranchDashboardControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String URI = "/api/v1/dashboard/branch/field-outbounds";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private BranchFieldOutboundDashboardService branchFieldOutboundDashboardService;

    @MockitoBean
    private BranchLowStockDashboardService branchLowStockDashboardService;

    private MvcTestResult callAs(Role role, String period) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(URI)
                .with(jwt()
                        .jwt(token -> token.subject("9").claim("role", role.name()).claim("warehouseId", 20))
                        .authorities(new SimpleGrantedAuthority("ROLE_" + role.name())));
        if (period != null) {
            request.param("period", period);
        }
        return request.exchange();
    }

    private static void assertError(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().doesNotHavePath("$.data");
    }

    private static BranchFieldOutboundDashboardResponse response(Long amount, Long totalAmount) {
        Map<FieldOutboundReason, Long> reasonCounts = new EnumMap<>(FieldOutboundReason.class);
        reasonCounts.put(FieldOutboundReason.REPAIR, 1L);
        reasonCounts.put(FieldOutboundReason.REPLACEMENT, 0L);
        reasonCounts.put(FieldOutboundReason.INSPECTION, 0L);
        reasonCounts.put(FieldOutboundReason.OTHER, 0L);
        return new BranchFieldOutboundDashboardResponse(DashboardPeriod.TODAY, LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 14), new FieldOutboundKpiResponse(1, 2, 3),
                new FieldOutboundSummaryResponse(1, 2, reasonCounts, totalAmount),
                List.of(new FieldOutboundMovementResponse(501L, Instant.parse("2026-12-14T01:42:00Z"), 214L,
                        "BRK-PAD", "브레이크 패드", "SET", 2, "REPAIR", null, "WO-2026-0003", 7L, "BR007", "정민수",
                        amount)),
                false);
    }

    @Nested
    @DisplayName("역할별 접근")
    class Authorization {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할은 200이다")
        void allowsBranchRoles(String role) {
            MvcTestResult result = mvc.get().uri(URI)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken(role))
                    .exchange();

            assertThat(result).hasStatusOk();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("본사 역할은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
        void rejectsHqRoles(String role) {
            MvcTestResult result = mvc.get().uri(URI)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken(role))
                    .exchange();

            assertError(result, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            verifyNoInteractions(branchFieldOutboundDashboardService);
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED다")
        void rejectsMissingToken() {
            MvcTestResult result = mvc.get().uri(URI).exchange();

            assertError(result, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            verifyNoInteractions(branchFieldOutboundDashboardService);
        }
    }

    @Nested
    @DisplayName("현장 출고 내역 조회")
    class GetFieldOutbounds {

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = Role.class, names = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("period를 생략하면 TODAY로 토큰의 역할, 소속 창고와 함께 서비스에 넘긴다")
        void defaultsToToday(Role role) {
            MvcTestResult result = callAs(role, null);

            assertThat(result).hasStatusOk();
            verify(branchFieldOutboundDashboardService)
                    .getFieldOutbounds(DashboardPeriod.TODAY, new AuthenticatedUser(9L, role, 20L));
        }

        @Test
        @DisplayName("LAST_7_DAYS를 서비스에 넘긴다")
        void bindsLast7Days() {
            MvcTestResult result = callAs(Role.BRANCH_MANAGER, "LAST_7_DAYS");

            assertThat(result).hasStatusOk();
            verify(branchFieldOutboundDashboardService).getFieldOutbounds(eq(DashboardPeriod.LAST_7_DAYS), any());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"WEEK", "today", "LAST_30_DAYS"})
        @DisplayName("TODAY, LAST_7_DAYS가 아닌 period는 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
        void rejectsUnknownPeriod(String period) {
            MvcTestResult result = callAs(Role.BRANCH_MANAGER, period);

            assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            verifyNoInteractions(branchFieldOutboundDashboardService);
        }

        @Test
        @DisplayName("KPI, 요약, 목록을 응답하고 사유별 건수는 네 키를, 숨긴 금액은 null 값을 내려 준다")
        void returnsResponse() {
            given(branchFieldOutboundDashboardService.getFieldOutbounds(any(), any())).willReturn(response(null, null));

            MvcTestResult result = callAs(Role.BRANCH_STAFF, "TODAY");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.period").isEqualTo("TODAY");
            assertThat(result).bodyJson().extractingPath("$.data.startDate").isEqualTo("2026-12-14");
            assertThat(result).bodyJson().extractingPath("$.data.kpi.last7DaysWorkOrderCount").isEqualTo(3);
            assertThat(result).bodyJson().extractingPath("$.data.summary.reasonCounts").isEqualTo(
                    Map.of("REPAIR", 1, "REPLACEMENT", 0, "INSPECTION", 0, "OTHER", 0));
            assertThat(result).bodyJson().hasPathSatisfying("$.data.summary.totalAmount",
                    value -> assertThat(value).isNull());
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].workOrderNumber")
                    .isEqualTo("WO-2026-0003");
            assertThat(result).bodyJson().extractingPath("$.data.movements[0].quantity").isEqualTo(2);
            assertThat(result).bodyJson().hasPathSatisfying("$.data.movements[0].amount",
                    value -> assertThat(value).isNull());
            assertThat(result).bodyJson().extractingPath("$.data.hasMore").isEqualTo(false);
        }

        @Test
        @DisplayName("User 서비스 실패는 503 USER_SERVICE_UNAVAILABLE이다")
        void returnsServiceUnavailable() {
            given(branchFieldOutboundDashboardService.getFieldOutbounds(any(), any()))
                    .willThrow(new StockException(StockErrorCode.USER_SERVICE_UNAVAILABLE));

            MvcTestResult result = callAs(Role.BRANCH_MANAGER, "TODAY");

            assertError(result, HttpStatus.SERVICE_UNAVAILABLE, "USER_SERVICE_UNAVAILABLE");
        }
    }

    @Nested
    @DisplayName("부족 재고 조회")
    class GetLowStocks {

        private static final String LOW_STOCKS_URI = "/api/v1/dashboard/branch/low-stocks";

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = Role.class, names = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할은 200이고 토큰의 역할과 소속 창고를 서비스에 넘긴다")
        void allowsBranchRoles(Role role) {
            MvcTestResult result = mvc.get().uri(LOW_STOCKS_URI)
                    .with(jwt()
                            .jwt(token -> token.subject("9").claim("role", role.name()).claim("warehouseId", 20))
                            .authorities(new SimpleGrantedAuthority("ROLE_" + role.name())))
                    .exchange();

            assertThat(result).hasStatusOk();
            verify(branchLowStockDashboardService).getLowStocks(new AuthenticatedUser(9L, role, 20L));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("본사 역할은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
        void rejectsHqRoles(String role) {
            MvcTestResult result = mvc.get().uri(LOW_STOCKS_URI)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken(role))
                    .exchange();

            assertError(result, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            verifyNoInteractions(branchLowStockDashboardService);
        }

        @Test
        @DisplayName("건수와 부족 재고 목록을 응답하고 찾지 못한 부품의 이름과 단위는 null 값으로 내려 준다")
        void returnsResponse() {
            given(branchLowStockDashboardService.getLowStocks(any())).willReturn(new BranchLowStockDashboardResponse(
                    2, 1, List.of(
                            new LowStockItemResponse(5012L, 31L, "ENG-OIL", null, null, 0, 0,
                                    StockStatus.OUT_OF_STOCK, 0),
                            new LowStockItemResponse(5013L, 32L, "BRK-PAD", "브레이크 패드", "SET", 3, 10,
                                    StockStatus.LOW, 6))));

            MvcTestResult result = mvc.get().uri(LOW_STOCKS_URI)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("BRANCH_STAFF"))
                    .exchange();

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.lowStockCount").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.outOfStockCount").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.items[0].status").isEqualTo("OUT_OF_STOCK");
            assertThat(result).bodyJson().hasPathSatisfying("$.data.items[0].itemName",
                    value -> assertThat(value).isNull());
            assertThat(result).bodyJson().extractingPath("$.data.items[1].last7DaysOutboundQuantity").isEqualTo(6);
        }

        @Test
        @DisplayName("Item 서비스 실패는 503 ITEM_SERVICE_UNAVAILABLE이다")
        void returnsServiceUnavailable() {
            given(branchLowStockDashboardService.getLowStocks(any()))
                    .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));

            MvcTestResult result = mvc.get().uri(LOW_STOCKS_URI)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("BRANCH_MANAGER"))
                    .exchange();

            assertError(result, HttpStatus.SERVICE_UNAVAILABLE, "ITEM_SERVICE_UNAVAILABLE");
        }
    }
}
