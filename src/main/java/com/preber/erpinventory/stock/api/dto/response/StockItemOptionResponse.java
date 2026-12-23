package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.repository.StockItemOptionQueryDto;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "창고별 부품 선택 후보")
public record StockItemOptionResponse(
        @Schema(description = "부품 ID (Item 서비스)", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "EN-FLT-001")
        String sku,

        @Schema(description = "부품명", example = "오일필터")
        String name,

        @Schema(description = "분류 ID", example = "2")
        Long categoryId,

        @Schema(description = "분류 경로 (대분류부터 소속 분류까지의 이름)", example = "[\"엔진\", \"필터\"]")
        List<String> categoryPath,

        @Schema(description = "단위 (EA: 개, SET: 세트, BOX: 박스, L: 리터, KG: 킬로그램, M: 미터)", example = "EA")
        String unit,

        @Schema(description = "선택한 창고에 재고 행이 있는지 여부 (false면 현재고 0)", example = "true")
        boolean stocked,

        @Schema(description = "선택한 창고의 현재고 (단위 기준 수량, 재고 행이 없으면 0)", example = "8")
        long currentQuantity,

        @Schema(description = "부품별 안전재고 (단위 기준 수량, 모든 창고 같은 값)", example = "10")
        long safetyQuantity,

        @Schema(description = "부족 여부 (재고 행이 있고 현재고가 안전재고 미만이면 true, 재고 행이 없으면 false)", example = "true")
        boolean shortage,

        @Schema(description = "기준 단가 (원)", example = "12000")
        long unitPrice
) {

    // 순서와 재고 값은 스냅샷 조회 결과를, 화면 표시 값은 Item 응답을 쓴다.
    // 부족은 재고 목록과 같은 기준이다. 재고 행이 없는 부품은 현재고 0이지만, 창고가 다루지 않는 부품이므로 부족으로 보지 않는다.
    public static StockItemOptionResponse of(StockItemOptionQueryDto row, ItemResponse item) {
        return new StockItemOptionResponse(row.itemId(), item.sku(), item.name(), row.categoryId(),
                item.categoryPath(), item.unit(), row.stocked(), row.currentQuantity(), row.safetyQuantity(),
                row.stocked() && StockStatus.isShortage(row.currentQuantity(), row.safetyQuantity()),
                item.unitPrice());
    }
}
