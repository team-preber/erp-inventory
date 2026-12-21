package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;
import java.time.Instant;

/**
 * 재고 목록과 현황 집계에 쓰는 재고 행.
 *
 * @param lastAdjustedAt 이 재고의 최근 ADJUST 이력 기록 시각. 조정 이력이 없으면 null
 */
public record StockQueryDto(Long id, Long itemId, String itemSku, Long warehouseId, String warehouseName,
                           long currentQuantity, Instant lastAdjustedAt) {

    @QueryProjection
    public StockQueryDto {
    }
}
