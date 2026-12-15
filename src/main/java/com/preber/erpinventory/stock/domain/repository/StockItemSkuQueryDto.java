package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;

/**
 * 재고 행에 저장된 부품 ID와 부품 코드. 부품 코드는 Item에서 바뀌지 않아 부품마다 하나다.
 */
public record StockItemSkuQueryDto(Long itemId, String itemSku) {

    @QueryProjection
    public StockItemSkuQueryDto {
    }
}
