package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.querydsl.core.annotations.QueryProjection;
import java.time.Instant;

/** 부품 스냅샷을 포함한 재고 이력 목록 한 행. */
public record StockMovementSummaryQueryDto(Long id, String itemSku, String itemName, String warehouseName,
                                        StockMovementType movementType, StockReferenceType referenceType,
                                        long deltaQuantity, String referenceNumber, Instant createdAt) {

    @QueryProjection
    public StockMovementSummaryQueryDto {
    }
}
