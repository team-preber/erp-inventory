package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "구매 주문 입고 라인. 주문 수량 전체를 한 번에 입고한다")
public record PurchaseReceiptLineRequest(
        @Schema(description = "주문 라인 번호", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "라인 번호는 필수입니다.")
        @Positive(message = "라인 번호는 양수여야 합니다.")
        Integer lineNumber,

        @Schema(description = "부품 ID (Item 서비스)", example = "214", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "부품 ID는 필수입니다.")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "입고 수량", example = "200", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "입고 수량은 필수입니다.")
        @Positive(message = "입고 수량은 1 이상이어야 합니다.")
        Long quantity
) {
}
