package com.preber.erpinventory.global.config;

import com.preber.erpcommon.redis.cache.ErpCacheConfigurationFactory;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.application.count.StockCountCache;
import com.preber.erpinventory.stock.application.overview.StockOverviewCache;
import java.time.Duration;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig {

    // 재고가 바뀌어도 지우지 않으므로 본사 재고 현황은 최대 이 시간만큼 늦게 보인다.
    private static final Duration STOCK_OVERVIEW_TTL = Duration.ofSeconds(30);
    // 건수가 바뀌는 변경이 커밋되면 지운다. 지우지 못했거나 그 순간 세던 조회가 이전 건수를 저장하면 이 시간까지 남는다.
    private static final Duration STOCK_COUNT_TTL = Duration.ofSeconds(30);

    @Bean
    RedisCacheManagerBuilderCustomizer stockOverviewCacheCustomizer(ErpCacheConfigurationFactory factory) {
        return builder -> builder.withCacheConfiguration(StockOverviewCache.CACHE_NAME,
                factory.create(StockOverviewResponse.class, STOCK_OVERVIEW_TTL));
    }

    @Bean
    RedisCacheManagerBuilderCustomizer stockCountCacheCustomizer(ErpCacheConfigurationFactory factory) {
        return builder -> builder.withCacheConfiguration(StockCountCache.CACHE_NAME,
                factory.create(Long.class, STOCK_COUNT_TTL));
    }
}
