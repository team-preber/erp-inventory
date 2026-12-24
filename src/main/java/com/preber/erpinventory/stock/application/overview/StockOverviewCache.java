package com.preber.erpinventory.stock.application.overview;

import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

/**
 * 본사 사용자에게 모두 같은 전사 재고 현황을 짧게 캐시한다. 지점 재고 현황에는 쓰지 않는다.
 * 캐시는 부가 기능이므로 Redis 오류는 로그만 남기고 DB에서 집계한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockOverviewCache {

    public static final String CACHE_NAME = "stock-overview";
    private static final String COMPANY_WIDE_KEY = "company-wide";

    private final CacheManager cacheManager;

    public StockOverviewResponse getCompanyWide(Supplier<StockOverviewResponse> loader) {
        Cache cache = cacheManager.getCache(CACHE_NAME);
        if (cache == null) {
            return loader.get();
        }
        StockOverviewResponse cached;
        try {
            cached = cache.get(COMPANY_WIDE_KEY, StockOverviewResponse.class);
        } catch (RuntimeException exception) {
            log.warn("재고 현황 캐시를 읽지 못해 DB에서 집계합니다.", exception);
            return loader.get();
        }
        if (cached != null) {
            return cached;
        }

        StockOverviewResponse loaded = loader.get();
        store(cache, loaded);
        return loaded;
    }

    // put은 트랜잭션 커밋 뒤로 미뤄져 저장 실패가 조회 실패로 번진다. 바로 저장하는 putIfAbsent로 여기서 처리한다.
    private static void store(Cache cache, StockOverviewResponse overview) {
        try {
            cache.putIfAbsent(COMPANY_WIDE_KEY, overview);
        } catch (RuntimeException exception) {
            log.warn("재고 현황을 캐시에 저장하지 못했습니다.", exception);
        }
    }
}
