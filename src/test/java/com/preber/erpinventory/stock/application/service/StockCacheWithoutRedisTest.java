package com.preber.erpinventory.stock.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.preber.erpcommon.redis.autoconfigure.ErpCacheAutoConfiguration;
import com.preber.erpinventory.global.config.CacheConfig;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.count.StockCounter;
import com.preber.erpinventory.stock.application.overview.StockOverviewReader;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockOverviewQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.domain.repository.StockSearchCondition;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Redis에 연결할 수 없어도 재고 건수와 현황을 DB에서 조회하는지 검증한다. */
class StockCacheWithoutRedisTest {

    private final StockRepository stockRepository = mock(StockRepository.class);
    private final StockMovementRepository stockMovementRepository = mock(StockMovementRepository.class);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class, CacheAutoConfiguration.class,
                    ErpCacheAutoConfiguration.class))
            .withUserConfiguration(CacheConfig.class)
            .withBean(StockRepository.class, () -> stockRepository)
            .withBean(StockMovementRepository.class, () -> stockMovementRepository)
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(StockCounter.class)
            .withBean(StockOverviewReader.class)
            .withPropertyValues("spring.application.name=erp-inventory", "spring.cache.type=redis",
                    "spring.data.redis.host=localhost", "spring.data.redis.port=1");

    @Test
    @DisplayName("전체 건수는 DB에서 세고, 캐시를 지우지 못해도 예외를 던지지 않는다")
    void countsFromDatabase() {
        StockSearchCondition unfiltered = new StockSearchCondition(null, null, null, null);
        given(stockRepository.countMatching(unfiltered)).willReturn(50L);

        runner.run(context -> {
            StockCounter stockCounter = context.getBean(StockCounter.class);

            assertThat(stockCounter.count(unfiltered, false)).isEqualTo(50);
            assertThatCode(stockCounter::evictCompanyWide).doesNotThrowAnyException();
        });
    }

    @Test
    @DisplayName("전사 현황은 DB에서 집계한다")
    void readsOverviewFromDatabase() {
        given(stockRepository.aggregateActiveWarehouseStocks(null)).willReturn(new StockOverviewQueryDto(40, 30, 20));
        given(stockMovementRepository.countMatching(any())).willReturn(3L);

        runner.run(context -> assertThat(context.getBean(StockOverviewReader.class).read(new StockAccessScope(null)))
                .isEqualTo(new StockOverviewResponse(40, 30, 20, 3)));
    }
}
