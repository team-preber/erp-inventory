package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;

/**
 * 부품별 출고 수량 합.
 *
 * @param itemId   부품 ID
 * @param quantity 출고 수량 합 (-delta_quantity의 합, 양수)
 */
public record ItemOutboundQuantityQueryDto(Long itemId, long quantity) {

    @QueryProjection
    public ItemOutboundQuantityQueryDto {
    }
}
