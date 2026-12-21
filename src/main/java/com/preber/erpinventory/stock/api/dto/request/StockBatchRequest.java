package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;

@Schema(description = "창고 부품 재고 일괄 조회 조건")
public record StockBatchRequest(
        @Schema(description = "창고 ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "창고를 선택해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "부품 ID 목록 (Item 서비스). 중복은 한 번만 응답한다", example = "[214, 215]",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "부품을 하나 이상 선택해 주세요.")
        List<@NotNull(message = "부품 ID는 필수입니다.") @Positive(message = "부품 ID는 양수여야 합니다.") Long> itemIds
) {
}
