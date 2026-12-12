package com.preber.erpinventory.warehouse.api.dto.request;

import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Schema(description = "창고 목록 검색 조건")
public record WarehouseSearchRequest(
        @Schema(description = "검색어 (앞뒤 공백 제거, 창고명, 창고 코드 부분 일치, 대소문자 무시, 생략 시 전체)", example = "서울")
        @Size(max = 50, message = "검색어는 50자 이하여야 합니다.")
        String keyword,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고, 생략 시 전체)", example = "BRANCH")
        WarehouseType type,

        @Schema(description = "활성 여부 (생략 시 전체)", example = "true")
        Boolean active,

        @Schema(description = "담당 공급 창고 ID (이 권역 창고에 소속된 지점 창고만 조회, 생략 시 전체)", example = "1")
        @Positive(message = "담당 공급 창고 ID는 양수여야 합니다.")
        Long supplyWarehouseId,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "20")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size,

        @Schema(description = """
                정렬 조건 (`필드,asc|desc`, 생략 시 `code,asc`, 정렬 조건은 하나만 지정)
                - 허용 필드: code, name, active
                """, example = "code,asc")
        @Size(max = 50, message = "정렬 조건은 50자 이하여야 합니다.")
        String sort
) {
}
