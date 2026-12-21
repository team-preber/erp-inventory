package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum StockErrorCode implements ErrorCode {
    // Stock
    STOCK_ADJUSTMENT_QUANTITY_ZERO(HttpStatus.BAD_REQUEST, "STOCK_ADJUSTMENT_QUANTITY_ZERO", "증가, 감소 수량은 1 이상이어야 합니다."),
    STOCK_ADJUSTMENT_MEMO_REQUIRED(HttpStatus.BAD_REQUEST, "STOCK_ADJUSTMENT_MEMO_REQUIRED", "기타 사유는 메모를 입력해 주세요."),
    STOCK_QUANTITY_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "STOCK_QUANTITY_OUT_OF_RANGE", "변경 후 재고가 0보다 작거나 허용 범위를 벗어납니다."),
    STOCK_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "STOCK_ITEM_NOT_FOUND", "부품을 찾을 수 없습니다."),
    STOCK_ITEM_INACTIVE(HttpStatus.CONFLICT, "STOCK_ITEM_INACTIVE", "비활성 부품의 재고는 변경할 수 없습니다."),
    STOCK_WAREHOUSE_INACTIVE(HttpStatus.CONFLICT, "STOCK_WAREHOUSE_INACTIVE", "비활성 창고의 재고는 변경할 수 없습니다."),
    STOCK_BELOW_RESERVED(HttpStatus.CONFLICT, "STOCK_BELOW_RESERVED", "조정 후 재고가 예약 재고보다 적습니다."),
    STOCK_ADJUSTMENT_NO_CHANGE(HttpStatus.CONFLICT, "STOCK_ADJUSTMENT_NO_CHANGE", "현재 재고와 같은 수량으로는 조정할 수 없습니다."),
    STOCK_VERSION_CONFLICT(HttpStatus.CONFLICT, "STOCK_VERSION_CONFLICT", "재고가 다른 요청으로 변경되었습니다. 현재 재고를 다시 조회해 주세요."),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "같은 요청 키로 다른 내용의 요청이 이미 처리되었습니다."),

    // Item
    ITEM_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "ITEM_SERVICE_UNAVAILABLE", "부품 정보를 확인할 수 없어 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "분류를 찾을 수 없습니다."),
    ITEM_SEARCH_ROOT_NOT_TOP_LEVEL(HttpStatus.BAD_REQUEST, "ITEM_SEARCH_ROOT_NOT_TOP_LEVEL", "대분류 필터에는 최상위 분류만 지정할 수 있습니다."),
    ITEM_SEARCH_CATEGORY_MISMATCH(HttpStatus.BAD_REQUEST, "ITEM_SEARCH_CATEGORY_MISMATCH", "선택한 분류가 대분류에 속하지 않습니다."),

    // User
    USER_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "USER_SERVICE_UNAVAILABLE", "처리자 정보를 확인할 수 없어 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),

    // FieldOutbound
    STOCK_INSUFFICIENT(HttpStatus.CONFLICT, "STOCK_INSUFFICIENT", "가용 재고가 부족합니다. 현재 재고를 다시 조회해 주세요."),
    FIELD_OUTBOUND_MEMO_REQUIRED(HttpStatus.BAD_REQUEST, "FIELD_OUTBOUND_MEMO_REQUIRED", "기타 사유는 메모를 입력해 주세요."),
    FIELD_OUTBOUND_ITEM_DUPLICATED(HttpStatus.BAD_REQUEST, "FIELD_OUTBOUND_ITEM_DUPLICATED", "같은 부품이 여러 줄에 있습니다. 한 줄로 합쳐 주세요."),

    // PurchaseReceipt
    PURCHASE_RECEIPT_LINE_DUPLICATED(HttpStatus.BAD_REQUEST, "PURCHASE_RECEIPT_LINE_DUPLICATED", "입고 라인 번호나 부품이 중복되었습니다."),
    PURCHASE_RECEIPT_MISMATCH(HttpStatus.CONFLICT, "PURCHASE_RECEIPT_MISMATCH", "이미 입고 반영된 구매 주문과 요청 내용이 다릅니다."),

    // SalesOrderStock
    SALES_ORDER_LINE_DUPLICATED(HttpStatus.BAD_REQUEST, "SALES_ORDER_LINE_DUPLICATED", "판매 주문 라인 번호나 부품이 중복되었습니다."),
    SALES_ORDER_STOCK_MISMATCH(HttpStatus.CONFLICT, "SALES_ORDER_STOCK_MISMATCH", "이미 재고 반영된 판매 주문과 요청 내용이 다릅니다."),

    // StockMovement
    WAREHOUSE_TYPE_FILTER_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "WAREHOUSE_TYPE_FILTER_NOT_ALLOWED", "지점 사용자는 창고 유형으로 검색할 수 없습니다."),
    STOCK_MOVEMENT_PERIOD_INCOMPLETE(HttpStatus.BAD_REQUEST, "STOCK_MOVEMENT_PERIOD_INCOMPLETE", "시작일과 종료일은 함께 지정해야 합니다."),
    STOCK_MOVEMENT_PERIOD_REVERSED(HttpStatus.BAD_REQUEST, "STOCK_MOVEMENT_PERIOD_REVERSED", "종료일은 시작일보다 앞설 수 없습니다."),
    STOCK_MOVEMENT_PERIOD_TOO_LONG(HttpStatus.BAD_REQUEST, "STOCK_MOVEMENT_PERIOD_TOO_LONG", "조회 기간은 최대 365일입니다."),
    STOCK_MOVEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "STOCK_MOVEMENT_NOT_FOUND", "재고 이력을 찾을 수 없습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
