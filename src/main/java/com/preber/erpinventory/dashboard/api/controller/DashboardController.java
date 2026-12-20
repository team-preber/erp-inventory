package com.preber.erpinventory.dashboard.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.api.dto.response.DashboardOverviewResponse;
import com.preber.erpinventory.dashboard.api.dto.response.RecentActivitySummaryResponse;
import com.preber.erpinventory.dashboard.application.service.DashboardActivityService;
import com.preber.erpinventory.dashboard.application.service.DashboardOverviewService;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.HqRoles;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "대시보드", description = "본사 대시보드 지표 조회 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardOverviewService dashboardOverviewService;
    private final DashboardActivityService dashboardActivityService;

    @Operation(
            summary = "본사 대시보드 KPI 통합 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF
                    - Item 활성 부품 수, 재고 현황(IV-02), 구매 주문 KPI(PO-02), 발주 KPI(SO-02)를 병렬로 조회해 펼친다
                    - 부족, 무재고는 전사 활성 창고의 재고 행(창고 x 부품) 수다. 부족은 현재고가 안전재고 미만인 행이며 안전재고가 있는 무재고 행도 포함한다
                    - PO, SO는 취소 주문을 빼고 등록일과 관계없이 전체 기간으로 센다
                    - 일부 서비스 조회에 실패하면 200이며 그 서비스의 값만 null이다. 0은 실제 집계값이 0일 때만 쓴다
                    - 부족, 무재고 판정에 Item의 안전재고가 필요해 Item이 실패하면 재고 값 3개도 null이다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공 (일부 값이 null일 수 있음)")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(responseCode = "503", description = "DASHBOARD_SERVICE_UNAVAILABLE: 모든 서비스 조회 실패")
    @HqRoles
    @GetMapping("/overview")
    public ErpResponse<DashboardOverviewResponse> getOverview(@AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(dashboardOverviewService.getOverview(AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "최근 7일 입출고 집계",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF
                    - 기간은 서울 기준 오늘을 포함한 최근 7일이다
                    - 활성 본사 창고의 PO 입고와 SO 출고를 주문 단위로 센다. 주문 안의 여러 부품 이력은 1건이다
                    - 지점 창고, 현장 출고, 수동 조정, 창고 간 이동은 세지 않는다
                    - days는 날짜 오름차순 7개이며 이력이 없는 날은 0이다. totals는 7일 합계다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @HqRoles
    @GetMapping("/charts/recent-activity")
    public ErpResponse<RecentActivitySummaryResponse> getRecentActivity() {
        return ErpResponse.ok(dashboardActivityService.getRecentActivity());
    }
}
