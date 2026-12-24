package com.preber.erpinventory.stock.application.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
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
class StockOverviewCacheTest {

    private static final StockOverviewResponse OVERVIEW = new StockOverviewResponse(40, 30, 20, 3);

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    @InjectMocks
    private StockOverviewCache stockOverviewCache;

    @BeforeEach
    void setUp() {
        given(cacheManager.getCache(StockOverviewCache.CACHE_NAME)).willReturn(cache);
    }

    @Test
    @DisplayName("캐시를 읽지 못하면 DB에서 집계한 값을 반환한다")
    void loadsWhenReadFails() {
        given(cache.get(any(), any(Class.class))).willThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(stockOverviewCache.getCompanyWide(() -> OVERVIEW)).isEqualTo(OVERVIEW);
    }

    @Test
    @DisplayName("캐시에 저장하지 못해도 집계한 값을 반환한다")
    void returnsLoadedWhenStoreFails() {
        given(cache.putIfAbsent(any(), any())).willThrow(new RedisConnectionFailureException("연결 실패"));

        assertThat(stockOverviewCache.getCompanyWide(() -> OVERVIEW)).isEqualTo(OVERVIEW);
    }
}
