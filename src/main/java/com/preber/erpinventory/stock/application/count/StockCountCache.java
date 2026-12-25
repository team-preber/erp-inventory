package com.preber.erpinventory.stock.application.count;

import java.util.function.LongSupplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

/**
 * 조건 없는 전사 재고 목록의 전체 건수를 짧게 캐시한다. 필터가 있거나 지점 범위인 건수에는 쓰지 않는다.
 * 캐시는 부가 기능이므로 Redis 오류는 로그만 남기고 DB에서 센다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockCountCache {

    public static final String CACHE_NAME = "stock-count";
    private static final String COMPANY_WIDE_KEY = "company-wide";

    private final CacheManager cacheManager;

    public long getCompanyWide(LongSupplier counter) {
        Cache cache = cacheManager.getCache(CACHE_NAME);
        if (cache == null) {
            return counter.getAsLong();
        }
        Long cached;
        try {
            cached = cache.get(COMPANY_WIDE_KEY, Long.class);
        } catch (RuntimeException exception) {
            log.warn("재고 건수 캐시를 읽지 못해 DB에서 셉니다.", exception);
            return counter.getAsLong();
        }
        if (cached != null) {
            return cached;
        }

        long counted = counter.getAsLong();
        store(cache, counted);
        return counted;
    }

    // evict는 트랜잭션 커밋 뒤로 미뤄지는데, 커밋 뒤에 부르면 실행되지 않는다. 바로 지우는 evictIfPresent를 쓴다.
    // 지우지 못해도 이미 커밋한 변경은 성공이고, 이전 건수는 TTL이 지나면 사라진다.
    public void evictCompanyWide() {
        Cache cache = cacheManager.getCache(CACHE_NAME);
        if (cache == null) {
            return;
        }
        try {
            cache.evictIfPresent(COMPANY_WIDE_KEY);
        } catch (RuntimeException exception) {
            log.warn("재고 건수 캐시를 지우지 못했습니다.", exception);
        }
    }

    // put은 트랜잭션 커밋 뒤로 미뤄져 저장 실패가 조회 실패로 번진다. 바로 저장하는 putIfAbsent로 여기서 처리한다.
    private static void store(Cache cache, long count) {
        try {
            cache.putIfAbsent(COMPANY_WIDE_KEY, count);
        } catch (RuntimeException exception) {
            log.warn("재고 건수를 캐시에 저장하지 못했습니다.", exception);
        }
    }
}
