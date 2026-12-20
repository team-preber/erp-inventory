package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.application.service.SalesOrderStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sales가 호출하는 판매 주문 재고 반영 내부 API. Gateway로 외부에 열지 않는다.
 * 호출 서비스가 요청 사용자의 토큰을 전달하므로 모든 역할에 열고, 명세에 없는 역할만 막는다.
 */
@Tag(name = "재고 이력 (내부)", description = "서비스 간 재고 반영 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/internal/v1/stock-movements")
@RequiredArgsConstructor
public class SalesOrderStockInternalController {

    private final SalesOrderStockService salesOrderStockService;

    @Operation(
            summary = "판매 주문 출고 재고 반영",
            description = """
                    - 호출 서비스: Sales (SO-05 판매 주문 승인)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 주문의 모든 라인 수량을 출고 창고 재고에서 한 번에 빼고 라인마다 OUTBOUND 원장을 남긴다. 부분 출고는 없다
                    - 한 라인이라도 가용 재고(현재고 - 예약 재고)가 부족하면 아무것도 반영하지 않고, 부족한 라인을 errors로 모두 알려 준다
                    - 재고 행이 없는 부품은 가용 재고 0으로 본다. Item 서비스는 부르지 않는다
                    - 주문 ID마다 한 번만 출고한다. 결과가 불분명하면 같은 본문으로 다시 보내면 되고, Idempotency-Key 헤더는 받지 않는다
                    - 이미 출고된 주문에 같은 내용을 보내면 재고를 다시 바꾸지 않고 처음 반영한 결과를 반환한다
                    - 이미 출고된 주문에 다른 내용을 보내면 409다
                    """
    )
    @ApiResponse(responseCode = "200", description = "반영 성공 또는 이미 반영된 같은 요청")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (필수 값 누락, 양수가 아닌 ID나 수량, 라인 없음이나 상한 초과, 길이 초과)
                    - SALES_ORDER_LINE_DUPLICATED: 라인 번호나 부품 중복
                    """
    )
    @ApiResponse(responseCode = "404", description = "WAREHOUSE_NOT_FOUND: 해당 ID의 창고 없음")
    @ApiResponse(
            responseCode = "409",
            description = """
                    - STOCK_INSUFFICIENT: 가용 재고 부족 (errors[].field는 lines[i].quantity, i는 요청 순번 0부터)
                    - STOCK_WAREHOUSE_INACTIVE: 비활성 창고
                    - SALES_ORDER_STOCK_MISMATCH: 이미 출고된 주문과 내용이 다름 (일부 라인만 있는 원장 포함)
                    """
    )
    @AllRoles
    @PostMapping("/sales-order-shipments")
    public ErpResponse<SalesOrderStockResponse> ship(@Valid @RequestBody SalesOrderStockRequest request) {
        return ErpResponse.ok(salesOrderStockService.ship(request));
    }

    @Operation(
            summary = "판매 주문 입고 재고 반영",
            description = """
                    - 호출 서비스: Sales (SO-08 판매 주문 도착 확인)
                    - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 주문의 모든 라인 수량을 지점 창고 재고에 한 번에 더하고 라인마다 INBOUND 원장을 남긴다. 부분 입고는 없다
                    - memo는 도착 메모로 원장에 남긴다
                    - 재고 행이 없는 부품은 새로 만든다. 비활성 부품도 반영한다
                    - 출고 원장과 대조하지 않는다. 출고 뒤에만 도착 확인할 수 있다는 순서는 Sales가 주문 상태로 보장한다
                    - 주문 ID마다 한 번만 입고한다. 결과가 불분명하면 같은 본문으로 다시 보내면 되고, Idempotency-Key 헤더는 받지 않는다
                    - 이미 입고된 주문에 같은 내용을 보내면 재고를 다시 바꾸지 않고 처음 반영한 결과를 반환한다
                    - 이미 입고된 주문에 다른 내용을 보내면 409다
                    """
    )
    @ApiResponse(responseCode = "200", description = "반영 성공 또는 이미 반영된 같은 요청")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (필수 값 누락, 양수가 아닌 ID나 수량, 라인 없음이나 상한 초과, 길이 초과)
                    - SALES_ORDER_LINE_DUPLICATED: 라인 번호나 부품 중복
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
                    - SALES_ORDER_STOCK_MISMATCH: 이미 입고된 주문과 내용이 다름 (일부 라인만 있는 원장 포함)
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 없음")
    @AllRoles
    @PostMapping("/sales-order-receipts")
    public ErpResponse<SalesOrderStockResponse> receive(@Valid @RequestBody SalesOrderStockRequest request) {
        return ErpResponse.ok(salesOrderStockService.receive(request));
    }
}
