package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "부품, 창고 현재고 조회 조건")
public record CurrentStockSearchRequest(
        @Schema(description = "부품 ID (Item 서비스)", example = "214", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "부품을 선택해 주세요.")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "창고 ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "창고를 선택해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId
) {
}
