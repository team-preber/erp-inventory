package com.preber.erpinventory.warehouse.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseInternalResponse;
import com.preber.erpinventory.warehouse.application.service.WarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 다른 서비스가 호출하는 창고 내부 API. Gateway로 외부에 열지 않는다.
 * 호출 서비스가 요청 사용자의 토큰을 전달하므로 모든 역할에 열고, 명세에 없는 역할만 막는다.
 */
@Tag(name = "창고 (내부)", description = "서비스 간 창고 조회 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/internal/v1/warehouses")
@RequiredArgsConstructor
public class WarehouseInternalController {

    private final WarehouseService warehouseService;

    @Operation(
            summary = "창고 단건 조회",
            description = """
                    - 호출 서비스: Procurement (구매 주문 납품 창고 검증, 창고명), User (지점 계정 소속 검증),
                      Sales (판매 주문 요청 지점 창고와 출고 창고인 담당 공급 창고 확인)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 조회만 하므로 실패하면 다시 보내도 된다
                    - 비활성 창고와 유형(HQ, BRANCH)에 관계없이 반환한다. 활성 여부와 유형 검증은 호출 서비스가 한다
                    - 지점 창고는 담당 공급 창고 ID와 이름을 함께 반환하고, 권역 창고(HQ)는 둘 다 null이다
                    - 공급 창고의 활성 여부는 반환하지 않는다. 필요하면 공급 창고 ID로 다시 조회한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "404", description = "WAREHOUSE_NOT_FOUND: 해당 ID의 창고 없음")
    @AllRoles
    @GetMapping("/{warehouseId}")
    public ErpResponse<WarehouseInternalResponse> getWarehouse(
            @Parameter(description = "창고 ID", example = "3") @PathVariable Long warehouseId) {
        return ErpResponse.ok(warehouseService.getWarehouseForInternal(warehouseId));
    }
}
