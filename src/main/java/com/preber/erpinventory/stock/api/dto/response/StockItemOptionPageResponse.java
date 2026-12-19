package com.preber.erpinventory.stock.api.dto.response;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.preber.erpcommon.web.response.PageResponse;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 창고별 부품 선택 목록 페이지. 공용 PageResponse의 필드를 펼쳐 같은 높이에 두고, 목록 전체 기준의 건수를 더한다.
 * content는 공용 계약대로 배열을 유지하고, 필터 전 건수는 content 밖에 둔다.
 */
@Schema(description = "창고별 부품 선택 목록 페이지")
public record StockItemOptionPageResponse(
        @JsonUnwrapped // json을 펼친다.
        PageResponse<StockItemOptionResponse> page,

        @Schema(description = "검색 조건에 맞는 전체 부품 수 (부족 필터와 페이지 조건 적용 전)", example = "40")
        long matchedCount,

        @Schema(description = "검색 조건에 맞는 부품 중 부족 부품 수 (부족 필터와 페이지 조건 적용 전)", example = "4")
        long shortageCount
) {
}
