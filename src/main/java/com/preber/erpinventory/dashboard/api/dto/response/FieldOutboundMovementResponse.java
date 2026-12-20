package com.preber.erpinventory.dashboard.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "현장 출고 내역의 한 행 (재고 이력 한 건)")
public record FieldOutboundMovementResponse(
        @Schema(description = "재고 이력 ID (재고 이력 상세 조회용)", example = "502")
        Long movementId,

        @Schema(description = "기록 일시", example = "2026-12-07T10:42:00+09:00")
        Instant createdAt,

        @Schema(description = "부품 ID", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "BRK-PAD-FR-001")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "브레이크 패드 (전륜)", nullable = true)
        String itemName,

        @Schema(description = "부품 단위 (Item에서 부품을 찾지 못하면 null)", example = "SET", nullable = true)
        String unit,

        @Schema(description = "출고 수량 (양수)", example = "2")
        long quantity,

        @Schema(description = "현장 출고 사유 (REPAIR, REPLACEMENT, INSPECTION, OTHER)", example = "REPAIR")
        String reason,

        @Schema(description = "사유 메모", example = "고객 차량 브레이크 교체", nullable = true)
        String memo,

        @Schema(description = "작업 번호", example = "WO-2026-0103")
        String workOrderNumber,

        @Schema(description = "처리자 사용자 ID", example = "7")
        Long actorUserId,

        @Schema(description = "처리자 사번", example = "BR002")
        String actorEmployeeNumber,

        @Schema(description = "처리자 이름", example = "정민수")
        String actorName,

        @Schema(description = "출고 금액 (원, 출고 수량 x 출고 당시 단가). BRANCH_STAFF이면 null",
                example = "77000", nullable = true)
        Long amount
) {

    // item이 null이면 Item에서 찾지 못한 부품이다. 재고는 fetch join으로 함께 읽은 값을 쓴다.
    public static FieldOutboundMovementResponse of(StockMovement movement, ItemResponse item, UserResponse actor,
                                                   boolean amountVisible) {
        long quantity = -movement.getDeltaQuantity();
        Long unitPrice = movement.getUnitPrice();
        Long amount = amountVisible && unitPrice != null ? quantity * unitPrice : null;
        return new FieldOutboundMovementResponse(
                movement.getId(),
                movement.getCreatedAt(),
                movement.getStock().getItemId(),
                movement.getStock().getItemSku(),
                item == null ? null : item.name(),
                item == null ? null : item.unit(),
                quantity,
                movement.getReason(),
                movement.getMemo(),
                movement.getReferenceNumber(),
                movement.getActorUserId(),
                actor.employeeNumber(),
                actor.name(),
                amount);
    }
}
