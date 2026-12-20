package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "재고 목록 검색 조건")
public record StockSearchRequest(
        @Schema(description = "검색어 (앞뒤 공백 제거 후 최대 50자, 부품 코드, 부품명 부분 일치, 대소문자 무시, 생략 시 전체)", example = "오일")
        @Size(max = 50, message = "검색어는 50자 이하여야 합니다.")
        String keyword,

        @Schema(description = "창고 ID 목록 (반복 쿼리, 하나라도 맞으면 조회, 생략 시 권한 범위의 모든 활성 창고)", example = "[1, 2]")
        List<@NotNull(message = "창고 ID를 입력해 주세요.") @Positive(message = "창고 ID는 양수여야 합니다.") Long> warehouseIds,

        @Schema(description = "재고 상태 (OUT_OF_STOCK: 없음, LOW: 부족(현재고 < 안전재고, 없음 포함), NORMAL: 정상, OVERSTOCK: 과잉, 생략 시 전체)", example = "LOW")
        StockStatus status,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "10")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size,

        @Schema(description = """
                정렬 조건 (`필드,asc|desc`, 생략 시 `itemName,asc`, 정렬 조건은 하나만 지정)
                - 허용 필드: itemSku, itemName, warehouseName, currentQuantity, safetyQuantity, status, lastAdjustedAt, shortagePriority
                - status: 없음, 부족, 정상, 과잉 순서
                - lastAdjustedAt: 조정 이력이 없는 행은 방향과 관계없이 마지막
                - shortagePriority: 상태 순서 다음 현재고/안전재고 비율 오름차순, 안전재고 0은 같은 상태의 뒤
                """, example = "itemName,asc")
        @Size(max = 50, message = "정렬 조건은 50자 이하여야 합니다.")
        String sort
) {

    // 검색어는 앞뒤 공백을 지운 값으로 길이를 검증한다.
    public StockSearchRequest {
        keyword = keyword == null ? null : keyword.strip();
    }
}
