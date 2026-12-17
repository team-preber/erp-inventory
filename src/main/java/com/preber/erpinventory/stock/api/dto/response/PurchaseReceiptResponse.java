package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * 구매 주문 입고 반영 결과. 처음 반영할 때와 재시도로 저장된 원장을 돌려줄 때 같은 값이다.
 * 아직 입고하지 않은 주문은 received=false이고 주문 ID 외의 값은 비어 있다.
 */
@Schema(description = "구매 주문 입고 반영 결과")
public record PurchaseReceiptResponse(
        @Schema(description = "입고 반영 여부", example = "true")
        boolean received,

        @Schema(description = "구매 주문 ID", example = "501")
        Long purchaseOrderId,

        @Schema(description = "구매 주문 번호. 반영 전이면 null", example = "PO-2026-0001", nullable = true)
        String orderNumber,

        @Schema(description = "납품 창고 ID. 반영 전이면 null", example = "1", nullable = true)
        Long warehouseId,

        @Schema(description = "반영 시각 (원장 기록 시각 중 가장 늦은 값). 반영 전이면 null",
                example = "2026-12-16T01:00:00Z", nullable = true)
        Instant appliedAt,

        @Schema(description = "라인 번호 순 재고 변화. 반영 전이면 빈 목록")
        List<PurchaseReceiptMovementResponse> movements
) {

    public static PurchaseReceiptResponse notReceived(Long purchaseOrderId) {
        return new PurchaseReceiptResponse(false, purchaseOrderId, null, null, null, List.of());
    }

    // 한 주문의 입고 원장(빈 목록이 아님)으로 만든다. 주문 번호와 창고는 모든 라인이 같다.
    public static PurchaseReceiptResponse of(Long purchaseOrderId, List<StockMovement> movements) {
        StockMovement first = movements.getFirst();
        Instant appliedAt = movements.stream()
                .map(StockMovement::getCreatedAt)
                .max(Comparator.naturalOrder())
                .orElseThrow();
        List<PurchaseReceiptMovementResponse> lines = movements.stream()
                .sorted(Comparator.comparing(StockMovement::getReferenceLineNumber))
                .map(PurchaseReceiptMovementResponse::from)
                .toList();
        return new PurchaseReceiptResponse(true, purchaseOrderId, first.getReferenceNumber(),
                first.getStock().getWarehouse().getId(), appliedAt, lines);
    }
}
