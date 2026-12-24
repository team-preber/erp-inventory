package com.preber.erpinventory.global.config;

import com.preber.erpcommon.redis.cache.ErpCacheConfigurationFactory;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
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

    @Bean
    RedisCacheManagerBuilderCustomizer stockOverviewCacheCustomizer(ErpCacheConfigurationFactory factory) {
        return builder -> builder.withCacheConfiguration(StockOverviewCache.CACHE_NAME,
                factory.create(StockOverviewResponse.class, STOCK_OVERVIEW_TTL));
    }
}
