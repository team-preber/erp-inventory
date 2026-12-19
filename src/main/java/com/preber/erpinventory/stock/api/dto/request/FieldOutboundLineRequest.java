package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "현장 출고 품목")
public record FieldOutboundLineRequest(
        @Schema(description = "활성 부품 ID (Item 서비스)", example = "214")
        @NotNull(message = "부품을 선택해 주세요.")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "출고 수량 (1 이상, 최대 1,000,000)", example = "2")
        @NotNull(message = "수량을 입력해 주세요.")
        @Positive(message = "수량은 1 이상이어야 합니다.")
        @Max(value = MAX_QUANTITY, message = "수량은 1,000,000 이하여야 합니다.")
        Long quantity,

        @Schema(description = "등록 방식 (BARCODE_SCAN: 바코드 스캔, MANUAL: 직접 선택)", example = "BARCODE_SCAN")
        @NotNull(message = "등록 방식을 선택해 주세요.")
        StockInputMethod inputMethod
) {

    private static final long MAX_QUANTITY = 1_000_000;
}
