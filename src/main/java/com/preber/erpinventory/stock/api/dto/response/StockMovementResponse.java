package com.preber.erpinventory.stock.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 재고 이력 상세. 단가가 없거나 금액 조회 권한이 없으면 금액 필드를 생략한다.
 */
public record StockMovementResponse(
        @Schema(description = "재고 이력 ID", example = "502")
        Long id,

        @Schema(description = "부품 코드", example = "BRK-PAD-FR-001")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "브레이크 패드 (전륜)", nullable = true)
        String itemName,

        @Schema(description = "부품 단위 (Item에서 부품을 찾지 못하면 null)", example = "SET", nullable = true)
        String unit,

        @Schema(description = "창고명", example = "서울 강남지점")
        String warehouseName,

        @Schema(description = "이동 유형 (INBOUND: 입고, OUTBOUND: 출고, FIELD_OUTBOUND: 현장 출고, ADJUST: 조정)", example = "FIELD_OUTBOUND")
        StockMovementResponseType movementType,

        @Schema(description = "부호가 있는 재고 증감 수량", example = "-2")
        long deltaQuantity,

        @Schema(description = "원천 유형 (PURCHASE_ORDER, SALES_ORDER, FIELD_OUTBOUND, MANUAL_ADJUSTMENT, TRANSFER)", example = "FIELD_OUTBOUND")
        StockReferenceType referenceType,

        @Schema(description = "PO, SO 원천 주문 ID. 다른 원천이면 null", example = "15", nullable = true)
        Long referenceId,

        @Schema(description = "원천 번호 (PO/SO 주문번호, WO 작업번호, ADJ 조정 번호). 없으면 null", example = "WO-1207-0103", nullable = true)
        String referenceNumber,

        @Schema(description = "저장된 변동 사유 (조정은 MISSING_RECEIPT, DAMAGE, STOCKTAKE, RETURN, OTHER)", example = "REPAIR")
        String reason,

        @Schema(description = "사유 메모", example = "입고 누락분 보정", nullable = true)
        String memo,

        @Schema(description = "처리자 사번", example = "BR002")
        String actorEmployeeNumber,

        @Schema(description = "처리자 이름", example = "정민수")
        String actorName,

        @Schema(description = "기록 일시", example = "2026-12-07T10:42:00+09:00")
        Instant createdAt,

        @Schema(description = "현장 출고 등록 방식 (BARCODE_SCAN, MANUAL). 다른 유형은 null", example = "BARCODE_SCAN", nullable = true)
        StockInputMethod inputMethod,

        @Schema(description = "현장 출고 당시 단가 (원). 단가가 없거나 BRANCH_STAFF이면 생략",
                example = "38500", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long unitPrice,

        @Schema(description = "현장 출고 금액 (원, 수량 절댓값 x 단가). 단가가 없거나 BRANCH_STAFF이면 생략",
                example = "77000", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long totalAmount
) {

    // item이 null이면 Item에서 찾지 못한 부품이다.
    public static StockMovementResponse of(StockMovement movement, ItemResponse item, UserResponse actor, boolean amountVisible) {
        // fetch join 이용해서 N + 1 문제 방지
        Long unitPrice = amountVisible ? movement.getUnitPrice() : null;
        Long totalAmount = unitPrice == null ? null : Math.abs(movement.getDeltaQuantity()) * unitPrice;
        return new StockMovementResponse(
                movement.getId(),
                movement.getStock().getItemSku(),
                item == null ? null : item.name(),
                item == null ? null : item.unit(),
                movement.getStock().getWarehouse().getName(),
                movement.getResponseType(),
                movement.getDeltaQuantity(),
                movement.getReferenceType(),
                movement.getReferenceId(),
                movement.getReferenceNumber(),
                movement.getReason(),
                movement.getMemo(),
                actor.employeeNumber(),
                actor.name(),
                movement.getCreatedAt(),
                movement.getInputMethod(),
                unitPrice,
                totalAmount);
    }
}
