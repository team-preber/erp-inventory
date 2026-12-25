package com.preber.erpinventory.stock.application.count;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.RedisConnectionFailureException;

@ExtendWith(MockitoExtension.class)
class StockCountCacheTest {

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    @InjectMocks
    private StockCountCache stockCountCache;

    @BeforeEach
    void setUp() {
        given(cacheManager.getCache(StockCountCache.CACHE_NAME)).willReturn(cache);
    }

    @Test
    @DisplayName("캐시를 읽지 못하면 DB에서 센 건수를 반환한다")
    void loadsWhenReadFails() {
        given(cache.get(any(), any(Class.class))).willThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(stockCountCache.getCompanyWide(() -> 50)).isEqualTo(50);
    }

    @Test
    @DisplayName("캐시에 저장하지 못해도 센 건수를 반환한다")
    void returnsLoadedWhenStoreFails() {
        given(cache.putIfAbsent(any(), any())).willThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(stockCountCache.getCompanyWide(() -> 50)).isEqualTo(50);
    }

    @Test
    @DisplayName("캐시를 지우지 못해도 예외를 던지지 않는다")
    void ignoresEvictFailure() {
        given(cache.evictIfPresent(any())).willThrow(new RedisConnectionFailureException("연결 실패"));

        assertThatCode(() -> stockCountCache.evictCompanyWide()).doesNotThrowAnyException();
    }
}
