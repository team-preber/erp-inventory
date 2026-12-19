package com.preber.erpinventory.stock.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 현장 출고 등록 결과. 품목은 요청 순서이며, 금액 조회 권한이 없으면(BRANCH_STAFF) 합계 금액을 생략한다.
 */
public record FieldOutboundResponse(
        @Schema(description = "작업 번호 (WO-YYYY-NNNN, 한 번의 등록에 속한 모든 품목 공통)", example = "WO-2026-0103")
        String referenceNumber,

        @Schema(description = "출고 창고 ID (소속 지점 창고)", example = "3")
        Long warehouseId,

        @Schema(description = "처리자 사용자 ID", example = "12")
        Long actorUserId,

        @Schema(description = "기록 일시", example = "2026-12-07T10:42:00+09:00")
        Instant createdAt,

        @Schema(description = "출고 사유 (REPAIR, REPLACEMENT, INSPECTION, OTHER)", example = "REPAIR")
        FieldOutboundReason reason,

        @Schema(description = "메모", example = "12가 3456 브레이크 수리", nullable = true)
        String memo,

        @Schema(description = "출고 품목 (요청 순서)")
        List<FieldOutboundLineResponse> lines,

        @Schema(description = "총 출고 수량", example = "5")
        long totalQuantity,

        @Schema(description = "총 금액 (원). BRANCH_STAFF이면 생략",
                example = "120500", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long totalAmount
) {

    // movements는 한 번의 등록에 속한 원장 전부이며 요청 순서로 정렬되어 있어야 한다.
    public static FieldOutboundResponse of(List<StockMovement> movements, Map<Long, ItemResponse> items,
                                           boolean amountVisible) {
        StockMovement first = movements.getFirst();
        List<FieldOutboundLineResponse> lines = movements.stream()
                .map(movement -> FieldOutboundLineResponse.of(
                        movement, items.get(movement.getStock().getItemId()), amountVisible))
                .toList();
        long totalQuantity = lines.stream().mapToLong(FieldOutboundLineResponse::quantity).sum();
        Long totalAmount = amountVisible
                ? lines.stream().mapToLong(FieldOutboundLineResponse::lineAmount).sum()
                : null;
        return new FieldOutboundResponse(
                first.getReferenceNumber(),
                first.getStock().getWarehouse().getId(),
                first.getActorUserId(),
                first.getCreatedAt(),
                FieldOutboundReason.valueOf(first.getReason()),
                first.getMemo(),
                lines,
                totalQuantity,
                totalAmount);
    }
}
