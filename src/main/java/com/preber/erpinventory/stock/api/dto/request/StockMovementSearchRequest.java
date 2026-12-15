package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "재고 이력 검색 조건")
public record StockMovementSearchRequest(
        @Schema(description = "검색어 (앞뒤 공백 제거 후 최대 50자, 부품 코드, 부품명 부분 일치, 대소문자 무시, 생략 시 전체)", example = "오일")
        @Size(max = 50, message = "검색어는 50자 이하여야 합니다.")
        String keyword,

        @Schema(description = "부품 ID 정확 일치 (부품 상세에서 진입할 때 사용, 생략 시 전체)", example = "214")
        @Positive(message = "부품 ID는 양수여야 합니다.")
        Long itemId,

        @Schema(description = "창고 ID (비활성 창고 포함, 지점 사용자는 소속 창고만, 생략 시 권한 범위 전체)", example = "1")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "창고 유형 (HQ, BRANCH, 본사 사용자만 지정, 생략 시 전체)", example = "HQ")
        WarehouseType warehouseType,

        @Schema(description = """
                이동 유형 (반복 쿼리, 하나라도 맞으면 조회, 생략 시 전체)
                - INBOUND: 입고, OUTBOUND: 출고(현장 출고 포함), FIELD_OUTBOUND: 현장 출고, ADJUST: 조정
                """, example = "[\"ADJUST\"]")
        List<@NotNull(message = "이동 유형을 입력해 주세요.") StockMovementResponseType> movementTypes,

        @Schema(description = "시작일 (서울 날짜, 포함, 종료일과 함께 지정, 둘 다 생략 시 오늘 포함 최근 30일)", example = "2026-12-01")
        LocalDate startDate,

        @Schema(description = "종료일 (서울 날짜, 포함, 시작일부터 최대 365일)", example = "2026-12-07")
        LocalDate endDate,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "50")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size,

        @Schema(description = """
                정렬 조건 (`필드,asc|desc`, 생략 시 `createdAt,desc`, 정렬 조건은 하나만 지정)
                - 허용 필드: createdAt, itemName, warehouseName, movementType, deltaQuantity
                - movementType: INBOUND, OUTBOUND, FIELD_OUTBOUND, ADJUST 순서
                """, example = "createdAt,desc")
        @Size(max = 50, message = "정렬 조건은 50자 이하여야 합니다.")
        String sort
) {

    // 비어 있는 검색어는 생략으로 처리하고, 나머지는 앞뒤 공백을 제거한 뒤 길이를 검증한다.
    public StockMovementSearchRequest {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
    }
}
