package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.stock.api.dto.request.StockBatchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockQuantityInternalResponse;
import com.preber.erpinventory.stock.application.service.StockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "재고 (내부)", description = "서비스 간 재고 조회 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/internal/v1/stocks")
@RequiredArgsConstructor
public class StockInternalController {

    private final StockService stockService;

    @Operation(
            summary = "창고 부품 재고 일괄 조회",
            description = """
                    - 호출 서비스: Procurement (구매 주문 상세의 라인별 현재고)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 조회만 하므로 실패하면 다시 보내도 된다
                    - 요청 순서로 부품마다 한 건을 반환한다. 중복 ID는 한 번만 반환한다
                    - 재고 행이 없으면 현재고 0으로 반환하고 재고 행을 만들지 않는다
                    - 창고 유형과 활성 여부는 검증하지 않는다. 검증은 호출 서비스가 한다
                    - Item 서비스를 호출하지 않으므로 부품 존재 여부는 확인하지 않는다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 창고 ID 또는 부품 ID 목록이 비었거나 양수가 아님")
    @ApiResponse(responseCode = "404", description = "WAREHOUSE_NOT_FOUND: 해당 ID의 창고 없음")
    @AllRoles
    @PostMapping("/batch")
    public ErpResponse<List<StockQuantityInternalResponse>> getStockQuantities(
            @Valid @RequestBody StockBatchRequest request) {
        return ErpResponse.ok(stockService.getStockQuantities(request.warehouseId(), request.itemIds()));
    }
}
