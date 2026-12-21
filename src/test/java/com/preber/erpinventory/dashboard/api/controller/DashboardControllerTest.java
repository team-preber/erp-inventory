package com.preber.erpinventory.dashboard.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.dashboard.api.dto.response.DailyActivityResponse;
import com.preber.erpinventory.dashboard.api.dto.response.DashboardOverviewResponse;
import com.preber.erpinventory.dashboard.api.dto.response.RecentActivitySummaryResponse;
import com.preber.erpinventory.dashboard.application.service.DashboardActivityService;
import com.preber.erpinventory.dashboard.application.service.DashboardOverviewService;
import com.preber.erpinventory.dashboard.exception.DashboardErrorCode;
import com.preber.erpinventory.dashboard.exception.DashboardException;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 대시보드 API의 응답 형식을 검증한다.
 * 역할별 접근은 DashboardControllerAuthorizationTest가 맡고, 여기서는 ADMIN 토큰으로 요청한다.
 */
@WebMvcTest(DashboardController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class DashboardControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String ADMIN_TOKEN = TOKENS.validToken("ADMIN");

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private DashboardActivityService dashboardActivityService;

    @MockitoBean
    private DashboardOverviewService dashboardOverviewService;

    private MvcTestResult get(String uri) {
        return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + ADMIN_TOKEN).exchange();
    }

    @Test
    @DisplayName("최근 7일 입출고 집계를 날짜 문자열과 합계로 200 응답한다")
    void getRecentActivity() {
        List<DailyActivityResponse> days = LocalDate.of(2026, 12, 14).datesUntil(LocalDate.of(2026, 12, 21))
                .map(date -> DailyActivityResponse.of(date, 1, 2))
                .toList();
        given(dashboardActivityService.getRecentActivity()).willReturn(RecentActivitySummaryResponse.from(days));

        MvcTestResult result = get("/api/v1/dashboard/charts/recent-activity");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.days").asArray().hasSize(7);
        assertThat(result).bodyJson().extractingPath("$.data.days[0].date").isEqualTo("2026-12-14");
        assertThat(result).bodyJson().extractingPath("$.data.days[0].outboundCount").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data.totals.inboundCount").isEqualTo(7);
        assertThat(result).bodyJson().extractingPath("$.data.totals.outboundCount").isEqualTo(14);
    }

    @Test
    @DisplayName("KPI를 200으로 응답하고 조회에 실패한 값은 필드를 빼지 않고 null로 내보낸다")
    void getOverviewWithNullKpis() {
        given(dashboardOverviewService.getOverview(new AuthenticatedUser(1L, Role.ADMIN, null))).willReturn(
                new DashboardOverviewResponse(40L, 17L, 18L, 0L, 2L, 4L, 1L, null, null, null));

        MvcTestResult result = get("/api/v1/dashboard/overview");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.totalSkuCount").isEqualTo(40);
        assertThat(result).bodyJson().extractingPath("$.data.recentAdjustmentCount").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.data.poOverdueCount").isEqualTo(1);
        assertThat(result).bodyJson().hasPathSatisfying("$.data.soRequestedCount", value -> assertThat(value).isNull());
    }

    @Test
    @DisplayName("모든 서비스 조회에 실패하면 503 DASHBOARD_SERVICE_UNAVAILABLE이다")
    void getOverviewAllFailed() {
        given(dashboardOverviewService.getOverview(new AuthenticatedUser(1L, Role.ADMIN, null)))
                .willThrow(new DashboardException(DashboardErrorCode.DASHBOARD_SERVICE_UNAVAILABLE));

        MvcTestResult result = get("/api/v1/dashboard/overview");

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("DASHBOARD_SERVICE_UNAVAILABLE");
        assertThat(result).bodyJson().doesNotHavePath("$.errors");
    }

    @Test
    @DisplayName("토큰의 사용자 ID와 역할을 서비스에 넘긴다")
    void passesUserFromToken() {
        given(dashboardOverviewService.getOverview(new AuthenticatedUser(42L, Role.HQ_STAFF, null))).willReturn(
                new DashboardOverviewResponse(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L));

        MvcTestResult result = mvc.get().uri("/api/v1/dashboard/overview")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("42", "HQ_STAFF"))
                .exchange();

        assertThat(result).hasStatusOk();
        verify(dashboardOverviewService).getOverview(new AuthenticatedUser(42L, Role.HQ_STAFF, null));
    }
}
