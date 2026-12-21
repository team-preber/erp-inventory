package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "구매 주문 입고 재고 반영 요청. 같은 주문의 재시도는 같은 본문으로 보낸다")
public record PurchaseReceiptRequest(
        @Schema(description = "구매 주문 ID (Procurement). 주문당 한 번만 반영한다", example = "501",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "구매 주문 ID는 필수입니다.")
        @Positive(message = "구매 주문 ID는 양수여야 합니다.")
        Long purchaseOrderId,

        @Schema(description = "구매 주문 번호. 원장의 원천 번호로 남긴다", example = "PO-2026-0001",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "구매 주문 번호는 필수입니다.")
        @Size(max = 50, message = "구매 주문 번호는 50자 이하여야 합니다.")
        String orderNumber,

        @Schema(description = "납품 창고 ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "창고를 선택해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "입고 처리 사용자 ID", example = "7", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "처리 사용자 ID는 필수입니다.")
        @Positive(message = "처리 사용자 ID는 양수여야 합니다.")
        Long actorUserId,

        @Schema(description = "입고 메모 (최대 500자)", example = "1차 입고", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String receiptMemo,

        @Schema(description = "주문 라인 목록. 라인 번호와 부품은 중복될 수 없다", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "입고 라인을 하나 이상 보내 주세요.")
        @Size(max = 100, message = "입고 라인은 100개 이하여야 합니다.")
        List<@NotNull(message = "입고 라인은 필수입니다.") @Valid PurchaseReceiptLineRequest> lines
) {
}
