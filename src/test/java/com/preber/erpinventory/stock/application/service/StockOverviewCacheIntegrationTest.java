package com.preber.erpinventory.stock.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

/** 전사 재고 현황이 실제 Redis에 30초 동안 저장되고, 캐시에 있으면 DB 연결을 쓰지 않는지 검증한다. */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class StockOverviewCacheIntegrationTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final AuthenticatedUser BRANCH = new AuthenticatedUser(2L, Role.BRANCH_MANAGER, 990_020L);
    private static final String CACHE_KEYS = "erp-inventory:cache:stock-overview::*";
    private static final String CACHE_KEY = "erp-inventory:cache:stock-overview::company-wide";

    @Autowired
    private StockService stockService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private HikariDataSource dataSource;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    @AfterEach
    void clearCache() {
        stringRedisTemplate.delete(CACHE_KEY);
    }

    @Test
    @DisplayName("본사 현황은 두 번째부터 DB 연결 없이 같은 값을 반환하고, 지점 현황은 저장하지 않는다")
    void cachesCompanyWideOverview() {
        stockService.getOverview(BRANCH);
        assertThat(stringRedisTemplate.keys(CACHE_KEYS)).isEmpty();

        StockOverviewResponse first = stockService.getOverview(ADMIN);
        // 캐시 저장은 응답을 기다리지 않는다.
        await().until(() -> stringRedisTemplate.hasKey(CACHE_KEY));
        assertThat(stringRedisTemplate.getExpire(CACHE_KEY, TimeUnit.SECONDS)).isBetween(20L, 30L);
        double acquired = acquiredConnections();

        assertThat(stockService.getOverview(ADMIN)).isEqualTo(first);

        assertThat(acquiredConnections()).isEqualTo(acquired);
        assertThat(meterRegistry.get("cache.gets").tag("cache", "stock-overview").tag("result", "hit")
                .functionCounter().count()).isEqualTo(1);
    }

    private double acquiredConnections() {
        return meterRegistry.get("hikaricp.connections.acquire").tag("pool", dataSource.getPoolName()).timer().count();
    }
}
