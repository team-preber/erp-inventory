package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.domain.model.StockAdjustmentReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Schema(description = "재고 조정 요청")
public record StockAdjustmentRequest(
        @Schema(description = "활성 부품 ID (Item 서비스)", example = "214")
        @NotNull(message = "부품을 선택해 주세요.")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "활성 창고 ID", example = "1")
        @NotNull(message = "창고를 선택해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "조정 방식 (INCREASE: 증가, DECREASE: 감소, SET: 실측량으로 설정)", example = "INCREASE")
        @NotNull(message = "조정 방식을 선택해 주세요.")
        StockAdjustmentType adjustmentType,

        @Schema(description = "수량 (INCREASE, DECREASE는 1 이상, SET은 0 이상의 최종 실측량, 최대 1,000,000)", example = "50")
        @NotNull(message = "수량을 입력해 주세요.")
        @PositiveOrZero(message = "수량은 0 이상이어야 합니다.")
        @Max(value = MAX_QUANTITY, message = "수량은 1,000,000 이하여야 합니다.")
        Long quantity,

        @Schema(description = "조정 사유 (MISSING_RECEIPT: 입고 누락, DAMAGE: 파손, STOCKTAKE: 실사 보정, RETURN: 반품, OTHER: 기타)",
                example = "MISSING_RECEIPT")
        @NotNull(message = "조정 사유를 선택해 주세요.")
        StockAdjustmentReason reason,

        @Schema(description = "메모 (최대 500자, 사유가 OTHER면 공백 제외 필수)", example = "입고 누락분 보정", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String memo,

        @Schema(description = "현재고 조회(GET /api/v1/stocks/current-quantity)에서 받은 재고 버전 (재고 행이 없으면 null)", example = "3", nullable = true)
        @PositiveOrZero(message = "버전은 0 이상이어야 합니다.")
        Long version
) {

    private static final long MAX_QUANTITY = 1_000_000;
}
