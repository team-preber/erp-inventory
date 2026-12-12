package com.preber.erpinventory.warehouse.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "창고 수정 요청 (코드, 유형, 활성 여부는 수정 불가)")
public record WarehouseUpdateRequest(
        @Schema(description = "창고명 (앞뒤 공백 제거 후 1~50자)", example = "서울 강남지점")
        @NotBlank(message = "창고명을 입력해 주세요.")
        @Size(max = 50, message = "창고명은 50자 이하여야 합니다.")
        String name,

        @Schema(description = """
                담당 공급 창고 ID
                - BRANCH: 바꿀 활성 HQ 창고 ID. 생략 또는 null이면 기존 담당 공급 창고 유지
                - HQ: 생략 또는 null만 허용
                """, example = "1", nullable = true)
        @Positive(message = "담당 공급 창고 ID는 양수여야 합니다.")
        Long supplyWarehouseId,

        @Schema(description = "주소 (생략하면 null로 초기화)", example = "서울특별시 강남구 테헤란로", nullable = true)
        @Size(max = 200, message = "주소는 200자 이하여야 합니다.")
        String address
) {

    // 창고명은 앞뒤 공백을 지운 값으로 검증하고 저장한다.
    public WarehouseUpdateRequest {
        name = name == null ? null : name.strip();
    }
}
