package com.preber.erpinventory.stock.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Schema(description = "창고별 부품 선택 목록 검색 조건")
public record StockItemOptionSearchRequest(
        @Schema(description = "조회할 활성 창고 ID (필수, 지점 역할은 소속 창고만)", example = "1")
        @NotNull(message = "창고 ID를 입력해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "검색어 (앞뒤 공백 제거 후 최대 100자, 부품명, 부품 코드 부분 일치, 대소문자 무시, 생략 시 전체)", example = "필터")
        @Size(max = 100, message = "검색어는 100자 이하여야 합니다.")
        String keyword,

        @Schema(description = "대분류 ID (대분류만 지정 가능, 하위 중분류의 부품 포함, 생략 시 전체)", example = "1")
        @Positive(message = "대분류 ID는 양수여야 합니다.")
        Long rootCategoryId,

        @Schema(description = "분류 ID (대분류면 하위 중분류의 부품 포함, 대분류 ID와 함께 지정하면 그 대분류에 속해야 함, 생략 시 전체)", example = "2")
        @Positive(message = "분류 ID는 양수여야 합니다.")
        Long categoryId,

        @Schema(description = "true면 부족 부품만 (생략 시 false)", example = "false")
        Boolean shortageOnly,

        @Schema(description = """
                정렬 조건 (`필드,asc|desc`, 생략 시 `stockRatio,asc`)
                - 허용 필드: stockRatio (현재고/안전재고 비율)
                """, example = "stockRatio,asc")
        @Size(max = 50, message = "정렬 조건은 50자 이하여야 합니다.")
        String sort,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "10")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size
) {

    // 검색어는 앞뒤 공백을 지운 값으로 길이를 검증한다.
    public StockItemOptionSearchRequest {
        keyword = keyword == null ? null : keyword.strip();
    }
}
