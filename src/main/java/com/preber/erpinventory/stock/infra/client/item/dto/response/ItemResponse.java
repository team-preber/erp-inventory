package com.preber.erpinventory.stock.infra.client.item.dto.response;

import java.util.List;

/**
 * Item 서비스의 부품 정보 중 재고 화면에 쓰는 값. 비활성 부품도 온다.
 *
 * @param barcode        부품 바코드. 없으면 null. 현장 출고 바코드 스캔에 쓴다
 * @param unit           부품 단위 코드 (EA, SET 등). 재고 서비스는 해석하지 않고 그대로 응답에 넣는다
 * @param safetyQuantity 부품별 안전재고. 모든 창고에 같은 값을 쓴다
 * @param unitPrice      부품 단가 (원). 현장 출고 원장에 출고 시점 단가로 남긴다
 */
public record ItemResponse(
        Long id,
        String sku,
        String name,
        List<String> categoryPath,
        String barcode,
        String unit,
        long safetyQuantity,
        Long unitPrice,
        boolean active)
{
}
