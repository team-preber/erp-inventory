package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.stock.api.dto.request.StockMovementSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.StockMovementSummaryResponse;
import com.preber.erpinventory.stock.application.service.StockMovementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "재고 이력", description = "입고, 출고, 현장 출고, 조정 재고 이력 조회 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/api/v1/stock-movements")
@RequiredArgsConstructor
public class StockMovementController {

    private final StockMovementService stockMovementService;

    @Operation(
            summary = "재고 이력 목록 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 전사, 지점 역할은 소속 지점 창고의 이력만 조회한다
                    - 비활성 창고와 비활성 부품의 이력도 조회한다
                    - 지정한 조건을 모두 만족하는 이력을 조회한다
                    - 기록 일시 정렬일 때만 dayMovementCount를 채운다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (검색어 길이, ID, 유형, 날짜 형식, 페이지 번호, 페이지 크기)
                    - STOCK_MOVEMENT_PERIOD_INCOMPLETE: 시작일과 종료일 중 하나만 지정
                    - STOCK_MOVEMENT_PERIOD_REVERSED: 종료일이 시작일보다 앞섬
                    - STOCK_MOVEMENT_PERIOD_TOO_LONG: 조회 기간이 365일 초과
                    - SORT_NOT_ALLOWED: 지원하지 않는 정렬 필드 또는 형식
                    - WAREHOUSE_TYPE_FILTER_NOT_ALLOWED: 지점 역할이 창고 유형을 지정
                    """
    )
    @ApiResponse(
            responseCode = "404",
            description = """
                    - WAREHOUSE_NOT_FOUND: 지점 역할이 소속 외 창고를 지정
                    - BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @AllRoles
    @GetMapping
    public ErpResponse<PageResponse<StockMovementSummaryResponse>> getMovements(
            @ParameterObject @Valid @ModelAttribute StockMovementSearchRequest request,
            @Parameter(hidden = true) JwtAuthenticationToken authentication) {
        return ErpResponse.ok(stockMovementService.getMovements(request, AuthenticatedUser.from(authentication)));
    }

    @Operation(
            summary = "재고 이력 상세 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 전사, 지점 역할은 소속 지점 창고의 이력만 조회한다
                    - 단가가 없거나 BRANCH_STAFF인 경우 unitPrice, totalAmount 키를 생략한다
                    - 금액 외에 유형에 해당하지 않는 필드는 null로 반환한다
                    - referenceId, actorEmployeeNumber, actorName은 원천 주문, 사용자 조회 연동 전까지 null이다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 이력 ID가 숫자가 아니거나 양수가 아님"
    )
    @ApiResponse(
            responseCode = "404",
            description = """
                    - STOCK_MOVEMENT_NOT_FOUND: 이력 없음 또는 지점 역할의 소속 외 창고 이력
                    - BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @AllRoles
    @GetMapping("/{movementId}")
    public ErpResponse<StockMovementResponse> getMovement(
            @Parameter(description = "재고 이력 ID", example = "502")
            @PathVariable @Positive Long movementId,
            @Parameter(hidden = true) JwtAuthenticationToken authentication) {
        return ErpResponse.ok(stockMovementService.getMovement(movementId, AuthenticatedUser.from(authentication)));
    }
}
