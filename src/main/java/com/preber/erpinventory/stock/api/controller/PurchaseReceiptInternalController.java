package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.service.PurchaseReceiptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 다른 서비스가 호출하는 재고 이력 내부 API. Gateway로 외부에 열지 않는다.
 * 호출 서비스가 요청 사용자의 토큰을 전달하므로 모든 역할에 열고, 명세에 없는 역할만 막는다.
 */
@Tag(name = "재고 이력 (내부)", description = "서비스 간 재고 반영 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/internal/v1/stock-movements")
@RequiredArgsConstructor
public class PurchaseReceiptInternalController {

    private final PurchaseReceiptService purchaseReceiptService;

    @Operation(
            summary = "구매 주문 입고 재고 반영",
            description = """
                    - 호출 서비스: Procurement (구매 주문 입고 처리)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 입고 처리자 ID는 전달된 액세스 토큰의 sub에서 읽는다
                    - 주문의 모든 라인 수량을 납품 창고 재고에 한 번에 더하고 라인마다 INBOUND 원장을 남긴다. 부분 입고는 없다
                    - 주문 ID마다 한 번만 반영한다. 결과가 불분명하면 같은 본문으로 다시 보내면 되고, Idempotency-Key 헤더는 받지 않는다
                    - 이미 반영된 주문에 같은 내용을 보내면 재고를 다시 바꾸지 않고 처음 반영한 결과를 반환한다
                    - 이미 반영된 주문에 다른 내용을 보내면 409다
                    - 재고 행이 없는 부품은 새로 만든다. 비활성 부품도 반영한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "반영 성공 또는 이미 반영된 같은 요청")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (필수 값 누락, 양수가 아닌 ID나 수량, 라인 없음이나 상한 초과, 길이 초과)
                    - PURCHASE_RECEIPT_LINE_DUPLICATED: 라인 번호나 부품 중복
                    - STOCK_QUANTITY_OUT_OF_RANGE: 반영 후 재고가 허용 범위를 벗어남
                    """
    )
    @ApiResponse(
            responseCode = "404",
            description = """
                    - WAREHOUSE_NOT_FOUND: 해당 ID의 창고 없음
                    - STOCK_ITEM_NOT_FOUND: Item 서비스에 없는 부품
                    """
    )
    @ApiResponse(
            responseCode = "409",
            description = """
                    - STOCK_WAREHOUSE_INACTIVE: 비활성 창고
                    - PURCHASE_RECEIPT_MISMATCH: 이미 반영된 주문과 내용이 다름 (일부 라인만 있는 원장 포함)
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 없음")
    @AllRoles
    @PostMapping("/purchase-receipts")
    public ErpResponse<PurchaseReceiptResponse> applyPurchaseReceipt(
            @Valid @RequestBody PurchaseReceiptRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        AuthenticatedUser user = AuthenticatedUser.from(jwt);
        return ErpResponse.ok(purchaseReceiptService.applyPurchaseReceipt(request, user.userId()));
    }

    @Operation(
            summary = "구매 주문 입고 결과 조회",
            description = """
                    - 호출 서비스: Procurement (구매 주문 취소 전 확인, 입고 반영 결과가 불분명할 때 확인)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 저장된 입고 원장으로 입고 반영 응답과 같은 값을 다시 만든다. 재고를 바꾸지 않고 Item 서비스도 부르지 않는다
                    - 원장이 없으면 404가 아니라 200과 received=false를 반환한다. 경로 오류나 배포 불일치로 생기는 404와 구분할 수 없으면,
                      입고된 주문을 입고 전으로 오인해 취소하는 사고가 날 수 있기 때문이다
                    """
    )
    @ApiResponse(responseCode = "200", description = "입고 결과. 입고 전이면 received=false")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 양수가 아닌 주문 ID")
    @AllRoles
    @GetMapping("/purchase-receipts/{purchaseOrderId}")
    public ErpResponse<PurchaseReceiptResponse> getPurchaseReceipt(
            @Parameter(description = "구매 주문 ID (Procurement 서비스)", example = "501")
            @PathVariable @Positive Long purchaseOrderId) {
        return ErpResponse.ok(purchaseReceiptService.getPurchaseReceipt(purchaseOrderId));
    }
}
