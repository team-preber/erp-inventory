package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "Item 서비스의 부품 스냅샷 동기화 요청")
public record ItemSnapshotBatchRequest(
        @Schema(description = "최신 부품 정보 목록 (1~1,000건)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "부품 스냅샷을 하나 이상 보내 주세요.")
        @Size(max = 1000, message = "부품 스냅샷은 1,000개 이하여야 합니다.")
        List<@NotNull(message = "부품 스냅샷은 필수입니다.") @Valid ItemSnapshotSyncRequest> items
) {
}
