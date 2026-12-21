package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ItemSnapshotSyncRequest(
        @Schema(description = "Item 부품 ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "부품 ID는 필수입니다.")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "부품명", example = "엔진오일", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "부품명은 필수입니다.")
        @Size(max = 100, message = "부품명은 100자 이하여야 합니다.")
        String itemName,

        @Schema(description = "부품별 안전재고 수량", example = "10", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "안전재고 수량은 필수입니다.")
        @PositiveOrZero(message = "안전재고 수량은 0 이상이어야 합니다.")
        Long safetyQuantity,

        @Schema(description = "부품 활성 여부", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "활성 여부는 필수입니다.")
        Boolean active,

        @Schema(description = "Item 서비스의 부품 버전", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "부품 버전은 필수입니다.")
        @PositiveOrZero(message = "부품 버전은 0 이상이어야 합니다.")
        Long sourceVersion
) {
}
