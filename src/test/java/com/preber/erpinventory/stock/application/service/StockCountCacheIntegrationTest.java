package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 조건 없는 전사 재고 목록의 전체 건수가 실제 Redis에 30초 동안 저장되고 다음 조회에 쓰이는지 검증한다. */
@SpringBootTest
@Transactional
@EnablePostgresTestContainer
@EnableRedisTestContainer
class StockCountCacheIntegrationTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final String CACHE_KEY = "erp-inventory:cache:stock-count::company-wide";

    @Autowired
    private StockService stockService;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private ItemSnapshotRepository itemSnapshotRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    @AfterEach
    void clearCache() {
        stringRedisTemplate.delete(CACHE_KEY);
    }

    @Test
    @DisplayName("첫 조회가 건수를 저장하고, 저장된 동안에는 재고가 늘어도 저장한 건수를 반환한다")
    void storesCount() {
        Warehouse warehouse = warehouseRepository.save(hq("T-COUNT-CACHE", "건수 캐시 창고"));
        for (long itemId = 1; itemId <= 3; itemId++) {
            itemSnapshotRepository.upsertUnlessOlder(itemId, "SKU-" + itemId, "부품" + itemId, null, 5, true, 0, Instant.now());
            stockRepository.save(stock(warehouse, itemId, "SKU-" + itemId, 10));
        }
        StockSearchRequest request = new StockSearchRequest(null, null, null, 0, 1, null);

        long counted = stockService.getStocks(request, ADMIN).getTotalElements();

        assertThat(counted).isGreaterThanOrEqualTo(3);
        assertThat(stringRedisTemplate.opsForValue().get(CACHE_KEY)).isEqualTo(Long.toString(counted));
        assertThat(stringRedisTemplate.getExpire(CACHE_KEY, TimeUnit.SECONDS)).isBetween(20L, 30L);
        stockRepository.save(stock(warehouse, 4L, "SKU-4", 10));
        assertThat(stockService.getStocks(request, ADMIN).getTotalElements()).isEqualTo(counted);
    }
}
