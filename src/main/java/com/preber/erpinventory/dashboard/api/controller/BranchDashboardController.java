package com.preber.erpinventory.dashboard.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import com.preber.erpinventory.dashboard.api.dto.response.BranchFieldOutboundDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.BranchLowStockDashboardResponse;
import com.preber.erpinventory.dashboard.application.service.BranchFieldOutboundDashboardService;
import com.preber.erpinventory.dashboard.application.service.BranchLowStockDashboardService;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.BranchRoles;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "지점 대시보드", description = "지점 대시보드 카드별 조회 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@RestController
@RequestMapping("/api/v1/dashboard/branch")
@RequiredArgsConstructor
public class BranchDashboardController {

    private final BranchFieldOutboundDashboardService branchFieldOutboundDashboardService;
    private final BranchLowStockDashboardService branchLowStockDashboardService;

    @Operation(
            summary = "지점 대시보드 현장 출고 내역 조회",
            description = """
                    - 허용 권한: BRANCH_MANAGER, BRANCH_STAFF
                    - 인증 정보의 소속 지점 창고 이력만 조회한다
                    - 원천 유형이 FIELD_OUTBOUND인 이력이 대상이며 등록 방식(바코드, 수동)은 구분하지 않는다
                    - 기간은 서울 날짜 기준이다. TODAY는 오늘, LAST_7_DAYS는 오늘 포함 최근 7일이며 생략하면 TODAY다
                    - 시작일 00:00 이상, 오늘 다음 날 00:00 미만의 이력을 조회한다
                    - kpi는 period와 관계없이 항상 오늘과 최근 7일 값이고, summary와 movements는 선택 기간 값이다
                    - 건수는 고유 작업 번호(WO) 수다. 등록마다 사유가 하나라 사유별 건수도 작업 번호로 센다
                    - 작업 번호의 가장 이른 기록 일시의 서울 날짜로 기간을 나눈다
                    - reasonCounts는 REPAIR, REPLACEMENT, INSPECTION, OTHER 네 키를 모두 내려 주며 없으면 0이다
                    - 금액은 출고 수량 x 출고 당시 단가다. BRANCH_STAFF이면 amount와 summary.totalAmount가 null이다
                    - movements는 기록 일시, ID 내림차순 최대 100건이며 더 있으면 hasMore가 true다
                    - 부품명과 단위는 Item에서 읽고, 찾지 못한 부품은 null이다
                    - 처리자 사번과 이름은 목록의 고유 처리자마다 User 서비스를 한 번씩 호출해 채운다. 처리자 스냅샷 컬럼 도입 시 User 호출 제거 예정이다
                    - 결과가 없으면 movements는 빈 배열, 건수와 수량은 0이다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: period가 TODAY, LAST_7_DAYS가 아님")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(responseCode = "404", description = "BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음")
    @ApiResponse(
            responseCode = "503",
            description = """
                    - ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패
                    - USER_SERVICE_UNAVAILABLE: User 서비스 응답 실패
                    """
    )
    @BranchRoles
    @GetMapping("/field-outbounds")
    public ErpResponse<BranchFieldOutboundDashboardResponse> getFieldOutbounds(
            @Parameter(description = "조회 기간 (TODAY: 오늘, LAST_7_DAYS: 오늘 포함 최근 7일, 생략 시 TODAY)",
                    example = "TODAY")
            @RequestParam(defaultValue = "TODAY") DashboardPeriod period,
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(branchFieldOutboundDashboardService.getFieldOutbounds(period, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "지점 대시보드 부족 재고 조회",
            description = """
                    - 허용 권한: BRANCH_MANAGER, BRANCH_STAFF
                    - 인증 정보의 소속 지점 창고 재고 행만 조회한다. 비활성 창고면 빈 결과다
                    - 부족 재고는 현재고가 안전재고 미만인 행이다. 재고 목록(IV-01)의 LOW 필터, 재고 현황(IV-02)의 lowStockCount와 같은 기준이다
                    - 안전재고가 있는 무재고는 부족에 포함하고 status는 OUT_OF_STOCK이다. 안전재고가 0인 행은 무재고여도 부족이 아니다
                    - lowStockCount는 부족 재고 행 수(무재고 포함)이고 items 개수와 같다. outOfStockCount는 그중 현재고 0인 행 수다
                    - 이 지점에 재고 행이 없는 부품은 세지 않는다
                    - 정렬은 IV-01 부족 우선 정렬과 같다. 무재고 먼저, 그다음 현재고/안전재고 비율 오름차순(안전재고 0은 같은 상태의 뒤), 동률은 재고 ID 오름차순
                    - last7DaysOutboundQuantity는 오늘 포함 최근 7일(서울 날짜) 이 창고의 현장 출고 수량 합이며 없으면 0이다
                    - 페이징 없이 전체 부족 재고를 내려 준다
                    - 안전재고, 부품명, 단위는 Item 서비스에서 재고 행의 부품을 일괄 조회한다. 찾지 못한 부품은 재고 목록과 같이 안전재고 0으로 보므로 부족 재고에 들지 않는다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(responseCode = "404", description = "BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음")
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @BranchRoles
    @GetMapping("/low-stocks")
    public ErpResponse<BranchLowStockDashboardResponse> getLowStocks(@AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(branchLowStockDashboardService.getLowStocks(AuthenticatedUser.from(jwt)));
    }
}
