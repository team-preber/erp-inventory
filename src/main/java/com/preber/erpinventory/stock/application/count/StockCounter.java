package com.preber.erpinventory.stock.application.count;

import com.preber.erpinventory.stock.application.event.StockCreated;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.domain.repository.StockSearchCondition;
import com.preber.erpinventory.warehouse.application.event.WarehouseActiveChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 재고 목록의 전체 건수를 센다. 필터 없는 전사 건수만 짧게 캐시한다.
 */
@Component
@RequiredArgsConstructor
public class StockCounter {

    public static final String CACHE_NAME = "stock-count";
    private static final String COMPANY_WIDE_KEY = "'company-wide'";

    private final StockRepository stockRepository;

    // 범위를 벗어난 페이지는 저장된 건수가 틀렸을 수 있으므로 다시 세어 실제 마지막 페이지를 알려 준다.
    @Cacheable(cacheNames = CACHE_NAME, key = COMPANY_WIDE_KEY,
            condition = "#condition.unfilteredCompanyWide && !#outOfRange")
    public long count(StockSearchCondition condition, boolean outOfRange) {
        return stockRepository.countMatching(condition);
    }

    // 전사 건수가 바뀌는 변경이 커밋되면 지운다. 커밋 전에 지우면 다른 조회가 이전 건수를 다시 저장할 수 있다.
    // beforeInvocation이어야 지워질 때까지 기다리므로 다음 조회가 이전 건수를 읽지 않는다.
    @TransactionalEventListener({StockCreated.class, WarehouseActiveChanged.class})
    @CacheEvict(cacheNames = CACHE_NAME, key = COMPANY_WIDE_KEY, beforeInvocation = true)
    public void evictCompanyWide() {
    }
}
