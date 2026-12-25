package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptLineRequest;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentType;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockAdjustmentReason;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.application.service.WarehouseService;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 조건 없는 전사 재고 건수를 30초 동안 저장하고, 건수가 바뀌는 변경이 커밋되면 지우는지 실제 Redis로 검증한다.
 * 커밋 뒤 동작을 확인하므로 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class StockCountCacheEvictionTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final String CACHE_KEY = "erp-inventory:cache:stock-count::company-wide";
    private static final StockSearchRequest FIRST_PAGE = new StockSearchRequest(null, null, null, 0, 1, null);
    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 주문 ID
    private static final AtomicLong IDS = new AtomicLong(9_000_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private StockService stockService;

    @Autowired
    private PurchaseReceiptService purchaseReceiptService;

    @Autowired
    private SalesOrderStockService salesOrderStockService;

    @Autowired
    private StockAdjustmentService stockAdjustmentService;

    @Autowired
    private WarehouseService warehouseService;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StockItemReader stockItemReader;

    private Warehouse hq;
    private Warehouse branch;
    private Stock existing;
    private long newItemId;
    private long counted;

    @BeforeEach
    void setUp() {
        hq = warehouseRepository.save(hq(code(), "건수 캐시 본사 창고"));
        branch = warehouseRepository.save(branch(code(), "건수 캐시 지점 창고", hq));
        existing = saveStock(hq);
        saveStock(branch);
        newItemId = IDS.incrementAndGet();
        given(stockItemReader.readItem(anyLong())).willAnswer(invocation -> item(invocation.getArgument(0)));
        given(stockItemReader.readItems(anyCollection())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(), StockCountCacheEvictionTest::item));
        });

        stringRedisTemplate.delete(CACHE_KEY);
        counted = countCompanyWide();
        // 캐시 저장은 응답을 기다리지 않는다.
        await().until(() -> stringRedisTemplate.hasKey(CACHE_KEY));
    }

    @AfterEach
    void tearDown() {
        for (Long id : List.of(branch.getId(), hq.getId())) {
            jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM item_snapshots WHERE item_id IN (SELECT item_id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
            jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
        }
        stringRedisTemplate.delete(CACHE_KEY);
    }

    @Test
    @DisplayName("센 건수를 30초 동안 저장하고, 저장된 동안에는 저장한 건수를 반환한다")
    void storesCount() {
        assertThat(stringRedisTemplate.opsForValue().get(CACHE_KEY)).isEqualTo(Long.toString(counted));
        assertThat(stringRedisTemplate.getExpire(CACHE_KEY, TimeUnit.SECONDS)).isBetween(20L, 30L);

        saveStock(hq);

        assertThat(countCompanyWide()).isEqualTo(counted);
    }

    @Test
    @DisplayName("구매 입고로 새 재고 행이 생기면 다음 조회의 전체 건수에 바로 반영된다")
    void evictsWhenPurchaseReceiptCreatesStock() {
        receivePurchase(newItemId);

        assertThat(countCompanyWide()).isEqualTo(counted + 1);
    }

    @Test
    @DisplayName("판매 주문 입고로 새 재고 행이 생기면 다음 조회의 전체 건수에 바로 반영된다")
    void evictsWhenSalesOrderReceiptCreatesStock() {
        salesOrderStockService.receive(new SalesOrderStockRequest(IDS.incrementAndGet(), "SO-2026-0001",
                branch.getId(), 7L, null, List.of(new SalesOrderStockLineRequest(1, newItemId, 5L))));

        assertThat(countCompanyWide()).isEqualTo(counted + 1);
    }

    @Test
    @DisplayName("재고 조정으로 새 재고 행이 생기면 다음 조회의 전체 건수에 바로 반영된다")
    void evictsWhenAdjustmentCreatesStock() {
        adjust(newItemId, null);

        assertThat(countCompanyWide()).isEqualTo(counted + 1);
    }

    @Test
    @DisplayName("창고를 비활성화하거나 다시 활성화하면 다음 조회의 전체 건수에 바로 반영된다")
    void evictsWhenWarehouseActiveChanges() {
        warehouseService.changeWarehouseStatus(branch.getId(), new WarehouseStatusUpdateRequest(false));
        assertThat(countCompanyWide()).isEqualTo(counted - 1);

        warehouseService.changeWarehouseStatus(branch.getId(), new WarehouseStatusUpdateRequest(true));
        assertThat(countCompanyWide()).isEqualTo(counted);
    }

    @Test
    @DisplayName("있던 재고의 수량만 바뀌거나 창고 상태가 그대로면 캐시한 건수를 지우지 않는다")
    void keepsCacheWhenCountIsUnchanged() {
        receivePurchase(existing.getItemId());
        adjust(existing.getItemId(), stockRepository.findById(existing.getId()).orElseThrow().getVersion());
        warehouseService.changeWarehouseStatus(branch.getId(), new WarehouseStatusUpdateRequest(true));

        assertThat(stringRedisTemplate.hasKey(CACHE_KEY)).isTrue();
    }

    @Test
    @DisplayName("새 재고 행을 만든 트랜잭션이 롤백되면 캐시한 건수를 지우지 않는다")
    void keepsCacheOnRollback() {
        transactionTemplate.executeWithoutResult(status -> {
            receivePurchase(newItemId);
            status.setRollbackOnly();
        });

        assertThat(stringRedisTemplate.hasKey(CACHE_KEY)).isTrue();
        assertThat(countCompanyWide()).isEqualTo(counted);
    }

    @Test
    @DisplayName("커밋하기 전에는 캐시한 건수를 지우지 않는다")
    void evictsOnlyAfterCommit() {
        transactionTemplate.executeWithoutResult(status -> {
            receivePurchase(newItemId);
            assertThat(stringRedisTemplate.hasKey(CACHE_KEY)).isTrue();
        });

        assertThat(stringRedisTemplate.hasKey(CACHE_KEY)).isFalse();
    }

    private long countCompanyWide() {
        return stockService.getStocks(FIRST_PAGE, ADMIN).getTotalElements();
    }

    private void receivePurchase(long itemId) {
        purchaseReceiptService.applyPurchaseReceipt(new PurchaseReceiptRequest(IDS.incrementAndGet(), "PO-2026-0001",
                hq.getId(), 7L, null, List.of(new PurchaseReceiptLineRequest(1, itemId, 5L))));
    }

    private void adjust(long itemId, Long version) {
        stockAdjustmentService.adjust(new StockAdjustmentRequest(itemId, hq.getId(), StockAdjustmentType.INCREASE, 3L,
                StockAdjustmentReason.MISSING_RECEIPT, null, version), UUID.randomUUID().toString(), ADMIN);
    }

    private Stock saveStock(Warehouse warehouse) {
        long itemId = IDS.incrementAndGet();
        jdbcTemplate.update("""
                INSERT INTO item_snapshots (item_id, sku, item_name, safety_quantity, active, source_version, synced_at)
                VALUES (?, ?, ?, 0, true, 0, now())""", itemId, "SKU-" + itemId, "부품" + itemId);
        return stockRepository.save(StockFixture.stock(warehouse, itemId, "SKU-" + itemId, 10));
    }

    private static ItemResponse item(long id) {
        return new ItemResponse(id, "SKU-" + id, "부품" + id, List.of("엔진"), null, "EA", 5, null, true);
    }

    private static String code() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
