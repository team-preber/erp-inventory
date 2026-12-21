package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.repository.StockMovementSummaryQueryDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "재고 이력 목록의 한 행")
public record StockMovementSummaryResponse(
        @Schema(description = "재고 이력 ID (상세 조회용)", example = "501")
        Long id,

        @Schema(description = "부품 코드", example = "ENG-OIL-5W30-1L")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "엔진오일 5W-30 1L", nullable = true)
        String itemName,

        @Schema(description = "창고명", example = "서울 창고")
        String warehouseName,

        @Schema(description = "이동 유형 (INBOUND: 입고, OUTBOUND: 출고, FIELD_OUTBOUND: 현장 출고, ADJUST: 조정)", example = "ADJUST")
        StockMovementResponseType movementType,

        @Schema(description = "부호가 있는 재고 증감 수량", example = "50")
        long deltaQuantity,

        @Schema(description = "원천 번호 (PO/SO 주문번호, WO 작업번호, ADJ 조정 번호). 없으면 null",
                example = "ADJ-2026-0001", nullable = true)
        String referenceNumber,

        @Schema(description = "기록 일시", example = "2026-12-07T10:30:00+09:00")
        Instant createdAt,

        @Schema(description = "기록 일시 정렬일 때 같은 서울 날짜의 검색 결과 전체 건수. 다른 정렬이면 null",
                example = "1", nullable = true)
        Long dayMovementCount
) {

    public static StockMovementSummaryResponse of(StockMovement movement, String itemName, Long dayMovementCount) {
        return new StockMovementSummaryResponse(
                movement.getId(),
                movement.getStock().getItemSku(),
                itemName,
                movement.getStock().getWarehouse().getName(),
                movement.getResponseType(),
                movement.getDeltaQuantity(),
                movement.getReferenceNumber(),
                movement.getCreatedAt(),
                dayMovementCount);
    }

    public static StockMovementSummaryResponse of(StockMovementSummaryQueryDto movement, Long dayMovementCount) {
        return new StockMovementSummaryResponse(movement.id(), movement.itemSku(), movement.itemName(),
                movement.warehouseName(), StockMovementResponseType.of(movement.movementType(), movement.referenceType(),
                movement.deltaQuantity()), movement.deltaQuantity(), movement.referenceNumber(), movement.createdAt(),
                dayMovementCount);
    }
}
