package com.preber.erpinventory.warehouse.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.global.security.ManagerRoles;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseCreateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseSearchRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseResponse;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseSummaryResponse;
import com.preber.erpinventory.warehouse.application.service.WarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "창고", description = "권역 창고(HQ)와 지점 창고(BRANCH) 관리 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/api/v1/warehouses")
@RequiredArgsConstructor
public class WarehouseController {

    // 지점 사용자의 소속 창고 ID(users.warehouse_id)를 담는 JWT claim. 본사 역할에는 없다.
    private static final String WAREHOUSE_ID_CLAIM = "warehouseId";
    private static final Set<String> BRANCH_ROLE_AUTHORITIES = Set.of("ROLE_BRANCH_MANAGER", "ROLE_BRANCH_STAFF");

    private final WarehouseService warehouseService;

    @Operation(
            summary = "창고 목록 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 모든 검색 조건은 생략할 수 있고 지정한 조건을 모두 만족하는 창고를 조회한다
                    - HQ와 BRANCH를 같은 창고 행으로 조회하며 권역별로 묶지 않는다
                    - 담당 공급 창고 선택지는 type=HQ, active=true로 조회한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (형식, 길이, 페이지 번호, 페이지 크기)
                    - SORT_NOT_ALLOWED: 지원하지 않는 정렬 필드 또는 형식
                    """
    )
    @AllRoles
    @GetMapping
    public ErpResponse<PageResponse<WarehouseSummaryResponse>> getWarehouses(
            @ParameterObject @Valid @ModelAttribute WarehouseSearchRequest request) {
        return ErpResponse.ok(warehouseService.getWarehouses(request));
    }

    @Operation(
            summary = "내 소속 창고 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 지점 역할은 인증 정보의 창고 ID에 해당하는 지점 창고를 반환한다
                    - 비활성 소속 창고도 반환한다
                    - ADMIN, HQ_MANAGER, HQ_STAFF 역할은 창고에 소속되지 않으므로 data가 없다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "404",
            description = "BRANCH_WAREHOUSE_NOT_FOUND: 인증 정보에 창고 ID가 없거나 숫자가 아님, 해당 ID의 지점 창고 없음"
    )
    @AllRoles
    @GetMapping("/me")
    public ErpResponse<WarehouseSummaryResponse> getMyWarehouse(
            @Parameter(hidden = true) JwtAuthenticationToken authentication) {
        return ErpResponse.ok(warehouseService.getMyWarehouse(
                isBranchUser(authentication), warehouseIdOf(authentication)));
    }

    @Operation(
            summary = "창고 상세 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 비활성 창고도 조회할 수 있다
                    - HQ 상세에만 담당 지점 창고 수(branchCount)를 넣는다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 창고 ID가 숫자가 아님"
    )
    @ApiResponse(
            responseCode = "404",
            description = "WAREHOUSE_NOT_FOUND: 창고 없음"
    )
    @AllRoles
    @GetMapping("/{warehouseId}")
    public ErpResponse<WarehouseResponse> getWarehouse(
            @Parameter(description = "창고 ID", example = "1")
            @PathVariable Long warehouseId) {
        return ErpResponse.ok(warehouseService.getWarehouse(warehouseId));
    }

    @Operation(
            summary = "창고 등록",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - 창고 코드는 서버가 유형별로 발급한다 (WH-HQ-001, WH-BR-001)
                    - HQ는 담당 공급 창고를 지정할 수 없고, BRANCH는 활성 HQ 창고를 지정해야 한다
                    - 등록한 창고는 활성 상태이며 재고는 만들지 않는다
                    """
    )
    @ApiResponse(responseCode = "201", description = "등록 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (형식, 길이, 필수 값)
                    - INVALID_SUPPLY_WAREHOUSE: BRANCH에 담당 공급 창고 누락, HQ에 담당 공급 창고 지정, 담당 공급 창고가 HQ가 아님
                    - SUPPLY_WAREHOUSE_NOT_FOUND: 담당 공급 창고 없음
                    """
    )
    @ApiResponse(
            responseCode = "409",
            description = "SUPPLY_WAREHOUSE_INACTIVE: 담당 공급 창고가 비활성"
    )
    @ManagerRoles
    @PostMapping
    public ErpResponse<WarehouseSummaryResponse> createWarehouse(
            @RequestBody @Valid WarehouseCreateRequest request) {
        return ErpResponse.created(warehouseService.createWarehouse(request));
    }

    @Operation(
            summary = "창고 수정",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - 창고 코드, 유형, 활성 여부는 수정할 수 없다
                    - 요청 값으로 전체를 교체하므로 주소를 생략하면 null이 된다
                    - BRANCH는 담당 공급 창고를 생략하면 기존 담당 공급 창고를 유지한다
                    - HQ는 담당 공급 창고를 지정할 수 없다
                    """
    )
    @ApiResponse(responseCode = "200", description = "수정 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (형식, 길이, 필수 값), 창고 ID가 숫자가 아님
                    - INVALID_SUPPLY_WAREHOUSE: HQ에 담당 공급 창고 지정, 담당 공급 창고가 HQ가 아님
                    - SUPPLY_WAREHOUSE_NOT_FOUND: 담당 공급 창고 없음
                    """
    )
    @ApiResponse(
            responseCode = "404",
            description = "WAREHOUSE_NOT_FOUND: 창고 없음"
    )
    @ApiResponse(
            responseCode = "409",
            description = "SUPPLY_WAREHOUSE_INACTIVE: 새로 지정한 담당 공급 창고가 비활성"
    )
    @ManagerRoles
    @PutMapping("/{warehouseId}")
    public ErpResponse<WarehouseSummaryResponse> updateWarehouse(
            @Parameter(description = "창고 ID", example = "102")
            @PathVariable Long warehouseId,
            @RequestBody @Valid WarehouseUpdateRequest request) {
        return ErpResponse.ok(warehouseService.updateWarehouse(warehouseId, request));
    }

    @Operation(
            summary = "창고 활성 상태 변경",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - 현재와 같은 상태로 변경해도 성공으로 응답한다
                    - 재고가 남아 있어도 비활성화할 수 있다
                    - 활성 지점 창고가 담당하는 HQ와 마지막 활성 HQ는 비활성화할 수 없다
                    - 진행 중(DRAFT, CONFIRMED) 구매 주문의 납품 창고인 HQ는 비활성화할 수 없다
                    - BRANCH를 다시 활성화하려면 담당 공급 창고가 활성 상태여야 한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "수정 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 활성 여부 누락 또는 잘못된 형식, 창고 ID가 숫자가 아님"
    )
    @ApiResponse(
            responseCode = "404",
            description = "WAREHOUSE_NOT_FOUND: 창고 없음"
    )
    @ApiResponse(
            responseCode = "409",
            description = """
                    - WAREHOUSE_HAS_ACTIVE_BRANCHES: 활성 지점 창고가 담당하는 HQ 비활성화
                    - LAST_ACTIVE_HQ_WAREHOUSE: 마지막 활성 HQ 비활성화
                    - WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS: 진행 중 구매 주문이 있는 HQ 비활성화
                    - SUPPLY_WAREHOUSE_INACTIVE: 담당 공급 창고가 비활성인 BRANCH 활성화
                    """
    )
    @ApiResponse(
            responseCode = "503",
            description = "PURCHASE_ORDER_CHECK_UNAVAILABLE: Procurement 응답 실패로 진행 중 구매 주문을 확인하지 못함"
    )
    @ManagerRoles
    @PatchMapping("/{warehouseId}/status")
    public ErpResponse<WarehouseSummaryResponse> changeWarehouseStatus(
            @Parameter(description = "창고 ID", example = "102")
            @PathVariable Long warehouseId,
            @RequestBody @Valid WarehouseStatusUpdateRequest request) {
        return ErpResponse.ok(warehouseService.changeWarehouseStatus(warehouseId, request));
    }

    // claim이 없거나 숫자로 읽을 수 없으면 null. 서비스가 소속 창고 없음(404)으로 처리한다.
    private static Long warehouseIdOf(JwtAuthenticationToken authentication) {
        String warehouseId = authentication.getToken().getClaimAsString(WAREHOUSE_ID_CLAIM);
        if (warehouseId == null) {
            return null;
        }
        try {
            return Long.valueOf(warehouseId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isBranchUser(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(BRANCH_ROLE_AUTHORITIES::contains);
    }
}
