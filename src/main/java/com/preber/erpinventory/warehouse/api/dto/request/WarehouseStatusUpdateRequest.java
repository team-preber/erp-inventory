package com.preber.erpinventory.warehouse.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "창고 활성 상태 변경 요청")
public record WarehouseStatusUpdateRequest(
        @Schema(description = "활성 여부", example = "false")
        @NotNull(message = "활성 여부를 입력해 주세요.")
        Boolean active
) {
}
