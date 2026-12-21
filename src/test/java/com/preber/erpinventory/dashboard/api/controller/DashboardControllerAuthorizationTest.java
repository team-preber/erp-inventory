package com.preber.erpinventory.dashboard.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.dashboard.application.service.DashboardActivityService;
import com.preber.erpinventory.dashboard.application.service.DashboardOverviewService;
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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 대시보드 API의 인증과 역할별 접근을 검증한다.
 * 테스트 키쌍으로 실제 서명한 JWT를 보내 서명, issuer, audience 검증까지 실제 설정으로 확인한다.
 */
@WebMvcTest(DashboardController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class DashboardControllerAuthorizationTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();

    private static final Set<String> ALL = Set.of("ADMIN", "HQ_MANAGER", "HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF");
    private static final Set<String> HQ = Set.of("ADMIN", "HQ_MANAGER", "HQ_STAFF");

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private DashboardActivityService dashboardActivityService;

    @MockitoBean
    private DashboardOverviewService dashboardOverviewService;

    /** 명세의 API별 허용 권한. */
    private record Endpoint(String name, String uri, Set<String> allowedRoles) {

        @Override
        public String toString() {
            return name;
        }
    }

    private static final Endpoint[] ENDPOINTS = {
            new Endpoint("DA-01 본사 대시보드 KPI 통합 조회", "/api/v1/dashboard/overview", HQ),
            new Endpoint("DA-03 최근 7일 입출고 집계", "/api/v1/dashboard/charts/recent-activity", HQ),
    };

    static Stream<Arguments> endpointsAndRoles() {
        return Arrays.stream(ENDPOINTS).flatMap(endpoint -> ALL.stream().sorted()
                .map(role -> Arguments.of(endpoint, role, endpoint.allowedRoles().contains(role))));
    }

    private MvcTestResult call(Endpoint endpoint, String token) {
        MockMvcRequestBuilder request = mvc.get().uri(endpoint.uri());
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return request.exchange();
    }

    @ParameterizedTest(name = "{0} / {1} / 허용 {2}")
    @MethodSource("endpointsAndRoles")
    @DisplayName("허용 권한에 있는 역할은 성공하고, 없는 역할은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
    void allowsOnlySpecifiedRoles(Endpoint endpoint, String role, boolean allowed) {
        MvcTestResult result = call(endpoint, TOKENS.validToken(role));

        if (allowed) {
            assertThat(result).hasStatusOk();
            return;
        }
        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).isNull();
        verifyNoInteractions(dashboardActivityService, dashboardOverviewService);
    }

    @Test
    @DisplayName("토큰이 없으면 401 UNAUTHORIZED다")
    void rejectsMissingToken() {
        MvcTestResult result = call(ENDPOINTS[0], null);

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("UNAUTHORIZED");
        verifyNoInteractions(dashboardActivityService, dashboardOverviewService);
    }

    @Test
    @DisplayName("서비스가 모르는 키로 서명한 토큰은 401이다")
    void rejectsForgedToken() {
        MvcTestResult result = call(ENDPOINTS[0], TestTokenFactory.fromRandomKeys().validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
