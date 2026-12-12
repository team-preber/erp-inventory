package com.preber.erpinventory.warehouse.api.dto.request;

import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "창고 등록 요청")
public record WarehouseCreateRequest(
        @Schema(description = "창고명 (앞뒤 공백 제거 후 1~50자)", example = "서울 서대문지점")
        @NotBlank(message = "창고명을 입력해 주세요.")
        @Size(max = 50, message = "창고명은 50자 이하여야 합니다.")
        String name,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고, 등록 후 변경 불가)", example = "BRANCH")
        @NotNull(message = "창고 유형을 선택해 주세요.")
        WarehouseType type,

        @Schema(description = "담당 공급 창고 ID (BRANCH는 활성 HQ 창고 필수, HQ는 생략 또는 null)",
                example = "1", nullable = true)
        @Positive(message = "담당 공급 창고 ID는 양수여야 합니다.")
        Long supplyWarehouseId,

        @Schema(description = "주소", example = "서울특별시 서대문구", nullable = true)
        @Size(max = 200, message = "주소는 200자 이하여야 합니다.")
        String address
) {

    // 창고명은 앞뒤 공백을 지운 값으로 검증하고 저장한다.
    public WarehouseCreateRequest {
        name = name == null ? null : name.strip();
    }
}
