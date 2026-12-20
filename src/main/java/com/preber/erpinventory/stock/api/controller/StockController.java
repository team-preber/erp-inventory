package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AllRoles;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.BranchRoles;
import com.preber.erpinventory.global.security.ManagerRoles;
import com.preber.erpinventory.stock.api.dto.request.CurrentStockSearchRequest;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.request.StockItemOptionSearchRequest;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.CurrentStockResponse;
import com.preber.erpinventory.stock.api.dto.response.FieldOutboundResponse;
import com.preber.erpinventory.stock.api.dto.response.ItemStockResponse;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionPageResponse;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.service.FieldOutboundService;
import com.preber.erpinventory.stock.application.service.StockAdjustmentService;
import com.preber.erpinventory.stock.application.service.StockItemOptionService;
import com.preber.erpinventory.stock.application.service.StockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "재고", description = "창고별 부품 재고 조회, 조정, 현장 출고 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@RestController
@RequestMapping("/api/v1/stocks")
@RequiredArgsConstructor
public class StockController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 120;

    private final StockService stockService;
    private final StockAdjustmentService stockAdjustmentService;
    private final FieldOutboundService fieldOutboundService;
    private final StockItemOptionService stockItemOptionService;

    @Operation(
            summary = "재고 목록 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 전사, 지점 역할은 소속 지점 창고의 재고만 조회한다
                    - 활성 창고의 실제 재고 행만 반환하며 비활성 부품의 재고도 포함한다
                    - 창고, 상태, 검색어 조건은 모두 만족해야 하고, 창고끼리는 하나라도 맞으면 된다
                    - 상태와 안전재고는 Item 서비스의 부품 안전재고로 계산한다
                    - 부족(LOW) 필터는 현재고가 안전재고 미만인 행을 반환한다. 안전재고가 있는 없음(OUT_OF_STOCK) 행도 포함하고, 안전재고가 0이면 제외한다. 각 행의 상태는 그대로 없음과 부족으로 나뉜다
                    - 검색, 상태 계산, 정렬을 모두 마친 뒤 페이지를 나눈다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (검색어 길이, 창고 ID, 상태, 페이지 번호, 페이지 크기)
                    - SORT_NOT_ALLOWED: 지원하지 않는 정렬 필드 또는 형식
                    """
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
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
    public ErpResponse<PageResponse<StockSummaryResponse>> getStocks(
            @ParameterObject @Valid @ModelAttribute StockSearchRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(stockService.getStocks(request, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "창고별 부품 선택 목록 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 창고 ID는 모든 역할에서 필수다. 본사는 활성 창고, 지점은 활성 소속 창고의 부품 후보를 조회한다
                    - 지점 역할이 소속 외 창고를 지정하면 창고 존재 여부와 관계없이 403이다
                    - 활성 부품의 기준 단가와 선택 창고의 현재고를 반환한다. 재고 행이 없는 부품은 stocked=false, 현재고 0이다
                    - 부족(shortage)은 재고 행이 있는 부품의 현재고가 안전재고 미만일 때만 true다. 재고 목록의 부족 필터와 같은 기준이며, 부족 필터와 부족 건수도 같은 기준이다
                    - 재고 행이 있는 부품을 현재고/안전재고 비율로 정렬한다 (asc: 부족한 순, desc: 넉넉한 순)
                    - 재고 행이 없는 부품은 현재고가 항상 0이고 부족이 아니므로 정렬 방향과 관계없이 맨 뒤에 둔다
                    - 안전재고가 0인 부품은 비율을 계산할 수 없으므로 정렬 방향과 관계없이 재고 행 있음, 없음 묶음 각각의 마지막에 둔다
                    - 비율이 같으면 부품 ID 오름차순으로 정렬한다
                    - 검색 일치 건수와 부족 건수는 부족 필터와 페이지 조건에 관계없이 반환한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (창고 ID 누락, 검색어 길이, 분류 ID, 페이지 번호, 페이지 크기)
                    - SORT_NOT_ALLOWED: 지원하지 않는 정렬 필드 또는 형식
                    - ITEM_SEARCH_ROOT_NOT_TOP_LEVEL: 대분류 ID에 중분류를 지정
                    - ITEM_SEARCH_CATEGORY_MISMATCH: 분류가 지정한 대분류에 속하지 않음
                    """
    )
    @ApiResponse(
            responseCode = "403",
            description = """
                    - ACCESS_DENIED: 허용 권한에 없는 역할
                    - WAREHOUSE_ACCESS_DENIED: 지점 역할이 소속 외 창고를 지정
                    """
    )
    @ApiResponse(
            responseCode = "404",
            description = """
                    - WAREHOUSE_NOT_FOUND: 창고 없음 또는 비활성 창고
                    - BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음
                    - CATEGORY_NOT_FOUND: 대분류 또는 분류 없음
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @AllRoles
    @GetMapping("/item-options")
    public ErpResponse<StockItemOptionPageResponse> searchItemOptions(
            @ParameterObject @Valid @ModelAttribute StockItemOptionSearchRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(stockItemOptionService.search(request, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "재고 현황 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 전사, 지점 역할은 소속 지점 창고로 집계한다
                    - 목록 검색 조건과 관계없이 활성 창고의 재고 행으로 집계한다
                    - 최근 조정 건수는 오늘 포함 최근 7일(서울 날짜)의 조정 이력 수이며 비활성 창고의 이력도 센다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(
            responseCode = "404",
            description = "BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음"
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @AllRoles
    @GetMapping("/overview")
    public ErpResponse<StockOverviewResponse> getOverview(
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(stockService.getOverview(AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "부품별 재고 상세 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 전사, 지점 역할은 소속 지점 창고의 재고와 이력만 조회한다
                    - 비활성 부품도 조회할 수 있다 (조정은 할 수 없다)
                    - 창고별 재고가 없으면 빈 배열과 합계 0을 반환한다
                    - 최근 이동은 기록 일시 내림차순 최대 5건이며 비활성 창고의 이력도 포함한다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 부품 ID가 숫자가 아니거나 양수가 아님"
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(
            responseCode = "404",
            description = """
                    - STOCK_ITEM_NOT_FOUND: 부품 없음
                    - BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @AllRoles
    @GetMapping("/items/{itemId}")
    public ErpResponse<ItemStockResponse> getItemStock(
            @Parameter(description = "부품 ID (Item 서비스)", example = "214")
            @PathVariable @Positive Long itemId,
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(stockService.getItemStock(itemId, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "부품, 창고 현재고 조회",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF
                    - 본사 역할은 모든 창고, 지점 역할은 소속 지점 창고만 조회한다
                    - 재고 조정 화면에서 부품과 창고를 고를 때마다 호출해 현재고와 조정 요청에 보낼 버전을 받는다
                    - 재고 행이 없으면 현재고 0, 버전 null을 반환한다
                    - Item 서비스를 호출하지 않으므로 부품 존재와 활성 여부는 확인하지 않는다 (조정 시 다시 검증)
                    - 비활성 창고도 조회할 수 있다
                    """
    )
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_INPUT_VALUE: 잘못된 입력 값 (부품 ID, 창고 ID 누락 또는 양수가 아님)"
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(
            responseCode = "404",
            description = """
                    - WAREHOUSE_NOT_FOUND: 창고 없음, 또는 지점 역할이 소속 외 창고를 지정
                    - BRANCH_WAREHOUSE_NOT_FOUND: 지점 역할의 인증 정보에 소속 창고 ID가 없음
                    """
    )
    @AllRoles
    @GetMapping("/current-quantity")
    public ErpResponse<CurrentStockResponse> getCurrentStock(
            @ParameterObject @Valid @ModelAttribute CurrentStockSearchRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ErpResponse.ok(stockService.getCurrentStock(request, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "재고 조정",
            description = """
                    - 허용 권한: ADMIN, HQ_MANAGER
                    - 활성 부품과 활성 창고의 재고만 조정할 수 있다
                    - INCREASE는 현재고에 더하고, DECREASE는 빼고, SET은 수량을 최종 실측량으로 바꾼다
                    - 재고 행이 없으면 version을 null로 보내고, 조정 결과가 양수일 때만 재고 행을 만든다
                    - 조정 번호(ADJ-YYYY-NNNN)는 서버가 발급해 이력에 저장한다
                    - 같은 Idempotency-Key와 같은 내용으로 다시 보내면 다시 조정하지 않고 최신 재고 요약을 반환한다
                    """
    )
    @ApiResponse(responseCode = "201", description = "조정 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (필수 값, 수량 범위, 메모 길이, Idempotency-Key 누락 또는 120자 초과)
                    - STOCK_ADJUSTMENT_QUANTITY_ZERO: 증가, 감소 수량이 0
                    - STOCK_ADJUSTMENT_MEMO_REQUIRED: 기타 사유의 메모 누락 또는 공백
                    - STOCK_QUANTITY_OUT_OF_RANGE: 조정 후 재고가 음수이거나 범위를 넘음
                    """
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(
            responseCode = "404",
            description = """
                    - STOCK_ITEM_NOT_FOUND: 부품 없음
                    - WAREHOUSE_NOT_FOUND: 창고 없음
                    """
    )
    @ApiResponse(
            responseCode = "409",
            description = """
                    - STOCK_ITEM_INACTIVE: 비활성 부품
                    - STOCK_WAREHOUSE_INACTIVE: 비활성 창고
                    - STOCK_BELOW_RESERVED: 조정 후 재고가 예약 재고보다 적음
                    - STOCK_ADJUSTMENT_NO_CHANGE: 현재 재고와 같은 수량으로 조정
                    - STOCK_VERSION_CONFLICT: 버전 불일치, 재고 행 동시 생성 (현재고를 다시 조회해야 함)
                    - IDEMPOTENCY_KEY_REUSED: 같은 키로 다른 내용의 조정이 이미 처리됨
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @ManagerRoles
    @PostMapping("/adjustments")
    public ErpResponse<StockSummaryResponse> adjustStock(
            @Parameter(description = "제출 단위 고유 키 (최대 120자, 재시도는 같은 키와 같은 내용으로 보낸다)",
                    example = "6a27d7b0-c424-4e3c-9ab4-5b773f6bd43e", required = true)
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody @Valid StockAdjustmentRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateIdempotencyKey(idempotencyKey);
        return ErpResponse.created(
                stockAdjustmentService.adjust(request, idempotencyKey, AuthenticatedUser.from(jwt)));
    }

    @Operation(
            summary = "현장 출고 등록",
            description = """
                    - 허용 권한: BRANCH_MANAGER, BRANCH_STAFF
                    - 인증 정보의 소속 지점 창고에서 출고하며 활성 부품만 출고할 수 있다
                    - 한 번의 등록에 속한 모든 품목은 서버가 발급한 작업 번호(WO-YYYY-NNNN) 하나를 공유한다
                    - 품목 하나라도 가용 재고(현재고 - 예약 재고)가 부족하면 아무것도 출고하지 않고, 부족한 품목을 errors로 모두 알려 준다
                    - 출고 시점 부품 단가를 이력에 남긴다. BRANCH_STAFF에게는 단가와 금액을 생략한다
                    - 같은 Idempotency-Key와 같은 내용으로 다시 보내면 다시 출고하지 않고 처음 결과를 반환한다 (품목 순서는 무관)
                    """
    )
    @ApiResponse(responseCode = "201", description = "출고 성공")
    @ApiResponse(
            responseCode = "400",
            description = """
                    - INVALID_INPUT_VALUE: 잘못된 입력 값 (필수 값, 품목 수, 수량 범위, 메모 길이, Idempotency-Key 누락 또는 120자 초과)
                    - FIELD_OUTBOUND_MEMO_REQUIRED: 기타 사유의 메모 누락 또는 공백
                    - FIELD_OUTBOUND_ITEM_DUPLICATED: 같은 부품이 여러 줄에 있음
                    """
    )
    @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
    @ApiResponse(
            responseCode = "404",
            description = """
                    - STOCK_ITEM_NOT_FOUND: 부품 없음
                    - BRANCH_WAREHOUSE_NOT_FOUND: 인증 정보에 소속 창고 ID가 없거나 창고가 없음
                    """
    )
    @ApiResponse(
            responseCode = "409",
            description = """
                    - STOCK_ITEM_INACTIVE: 비활성 부품
                    - STOCK_WAREHOUSE_INACTIVE: 비활성 창고
                    - STOCK_INSUFFICIENT: 가용 재고 부족 (errors[].field는 lines[i].quantity, i는 요청 순번 0부터)
                    - IDEMPOTENCY_KEY_REUSED: 같은 키로 다른 내용의 요청이 이미 처리됨
                    """
    )
    @ApiResponse(responseCode = "503", description = "ITEM_SERVICE_UNAVAILABLE: Item 서비스 응답 실패")
    @BranchRoles
    @PostMapping("/field-outbounds")
    public ErpResponse<FieldOutboundResponse> registerFieldOutbound(
            @Parameter(description = "제출 단위 고유 키 (최대 120자, 재시도는 같은 키와 같은 내용으로 보낸다)",
                    example = "6a27d7b0-c424-4e3c-9ab4-5b773f6bd43e", required = true)
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody @Valid FieldOutboundRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        validateIdempotencyKey(idempotencyKey);
        return ErpResponse.created(
                fieldOutboundService.register(request, idempotencyKey, AuthenticatedUser.from(jwt)));
    }

    // 헤더에 제약 어노테이션을 달면 메서드 검증으로 처리되어 본문 검증 오류의 필드 목록까지 응답에서 빠진다.
    // 본문은 다른 API처럼 필드 오류를 돌려주도록 헤더만 여기서 직접 검사한다.
    private static void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new CommonException(CommonErrorCode.INVALID_INPUT_VALUE);
        }
    }
}
