package com.preber.erpinventory.stock.application.count;

import com.preber.erpinventory.stock.application.event.StockCreated;
import com.preber.erpinventory.warehouse.application.event.WarehouseActiveChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 전사 재고 건수가 바뀌는 변경이 커밋되면 캐시한 건수를 지운다.
 * 커밋 전에 지우면 다른 조회가 이전 건수를 다시 저장할 수 있다. 롤백되면 지우지 않는다.
 */
@Component
@RequiredArgsConstructor
public class StockCountCacheEvictor {

    private final StockCountCache stockCountCache;

    @TransactionalEventListener({StockCreated.class, WarehouseActiveChanged.class})
    public void evict() {
        stockCountCache.evictCompanyWide();
    }
}
