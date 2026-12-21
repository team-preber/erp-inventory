package com.preber.erpinventory.stock.infra.client.item.dto.response;

import java.util.List;

/**
 * Item 서비스의 내부 부품 검색 결과 중 부품 선택 목록에 쓰는 값. 활성 부품만 온다.
 *
 * @param unit           부품 단위 코드 (EA, SET 등). 재고 서비스는 해석하지 않고 그대로 응답에 넣는다
 * @param safetyQuantity 부품별 안전재고. 모든 창고에 같은 값을 쓴다
 * @param unitPrice      부품 기준 단가 (원)
 */
public record ItemInternalSearchResponse(
        Long id,
        String sku,
        String name,
        Long categoryId,
        List<String> categoryPath,
        String unit,
        long safetyQuantity,
        long unitPrice
) {
}
