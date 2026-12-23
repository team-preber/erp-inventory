package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockSummaryQueryDto;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Comparator;

@Schema(description = "재고 요약 (창고별 부품 재고 한 행)")
public record StockSummaryResponse(
        @Schema(description = "재고 ID", example = "101")
        Long id,

        @Schema(description = "부품 ID (Item 서비스)", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "ENG-OIL-5W30-1L")
        String itemSku,

        @Schema(description = "부품명 (부품 스냅샷이 없으면 null)", example = "엔진오일 5W-30 1L", nullable = true)
        String itemName,

        @Schema(description = "창고 ID", example = "1")
        Long warehouseId,

        @Schema(description = "창고명", example = "서울 창고")
        String warehouseName,

        @Schema(description = "현재고 (예약 포함)", example = "245")
        long currentQuantity,

        @Schema(description = "부품별 안전재고 (모든 창고 같은 값, 부품 스냅샷이 없으면 0)", example = "50")
        long safetyQuantity,

        @Schema(description = "재고 상태 (OUT_OF_STOCK: 없음, LOW: 부족, NORMAL: 정상, OVERSTOCK: 과잉)", example = "OVERSTOCK")
        StockStatus status,

        @Schema(description = "최근 조정 일시 (조정 이력이 없으면 null)", example = "2026-12-07T10:30:00+09:00", nullable = true)
        Instant lastAdjustedAt
) {

    public static StockSummaryResponse of(StockSummaryQueryDto stock) {
        return new StockSummaryResponse(
                stock.id(),
                stock.itemId(),
                stock.itemSku(),
                stock.itemName(),
                stock.warehouseId(),
                stock.warehouseName(),
                stock.currentQuantity(),
                stock.safetyQuantity(),
                StockStatus.of(stock.currentQuantity(), stock.safetyQuantity()),
                stock.lastAdjustedAt());
    }

    // 지점 부족 재고 대시보드가 Item에서 받은 부품 정보로 만든다. 부품 정보가 없으면 이름 null, 안전재고 0이다.
    public static StockSummaryResponse of(StockQueryDto stock, ItemResponse item) {
        long safetyQuantity = item == null ? 0 : item.safetyQuantity();
        return new StockSummaryResponse(
                stock.id(),
                stock.itemId(),
                stock.itemSku(),
                item == null ? null : item.name(),
                stock.warehouseId(),
                stock.warehouseName(),
                stock.currentQuantity(),
                safetyQuantity,
                StockStatus.of(stock.currentQuantity(), safetyQuantity),
                stock.lastAdjustedAt());
    }

    // 부족 우선 정렬(IV-01 shortagePriority). 상태 순서(없음, 부족, 정상, 과잉) 다음 현재고/안전재고 비율 오름차순이다.
    // 안전재고 0은 비율이 없어 같은 상태의 뒤다. 재고 목록과 지점 대시보드 부족 재고가 같은 순서를 쓰도록 여기에 둔다.
    // 동률 정렬은 포함하지 않으므로 쓰는 쪽에서 재고 ID 등으로 이어 정렬한다.
    public static Comparator<StockSummaryResponse> shortagePriority() {
        return Comparator.comparing(StockSummaryResponse::status)
                .thenComparingDouble(StockSummaryResponse::safetyRatio);
    }

    private static double safetyRatio(StockSummaryResponse stock) {
        if (stock.safetyQuantity() == 0) {
            return Double.POSITIVE_INFINITY;
        }
        return (double) stock.currentQuantity() / stock.safetyQuantity();
    }

    public static StockSummaryResponse of(Stock stock, ItemResponse item, Instant lastAdjustedAt) {
        return new StockSummaryResponse(
                stock.getId(),
                stock.getItemId(),
                stock.getItemSku(),
                item.name(),
                stock.getWarehouse().getId(),
                stock.getWarehouse().getName(),
                stock.getCurrentQuantity(),
                item.safetyQuantity(),
                StockStatus.of(stock.getCurrentQuantity(), item.safetyQuantity()),
                lastAdjustedAt);
    }
}
