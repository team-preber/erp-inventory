package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "부품 상세의 최근 재고 이동")
public record RecentStockMovementResponse(
        @Schema(description = "재고 이력 ID (이력 상세 조회용)", example = "501")
        Long id,

        @Schema(description = "창고명", example = "서울 창고")
        String warehouseName,

        @Schema(description = "이동 유형 (INBOUND: 입고, OUTBOUND: 출고, FIELD_OUTBOUND: 현장 출고, ADJUST: 조정)", example = "ADJUST")
        StockMovementResponseType movementType,

        @Schema(description = "부호가 있는 재고 증감 수량", example = "50")
        long deltaQuantity,

        @Schema(description = "기록 일시", example = "2026-12-07T10:30:00+09:00")
        Instant createdAt
) {

    public static RecentStockMovementResponse from(StockMovement movement) {
        return new RecentStockMovementResponse(
                movement.getId(),
                movement.getStock().getWarehouse().getName(),
                movement.getResponseType(),
                movement.getDeltaQuantity(),
                movement.getCreatedAt());
    }
}
