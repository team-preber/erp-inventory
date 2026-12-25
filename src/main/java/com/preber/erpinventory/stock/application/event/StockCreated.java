package com.preber.erpinventory.stock.application.event;

/** 창고에 없던 부품의 재고 행이 새로 생겼음을 서비스 안에 알린다. 한 트랜잭션에서 여러 행이 생겨도 한 번만 발행한다. */
public record StockCreated(Long warehouseId) {
}
