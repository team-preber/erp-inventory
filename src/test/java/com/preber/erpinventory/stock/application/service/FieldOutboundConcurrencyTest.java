package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundLineRequest;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundRequest;
import com.preber.erpinventory.stock.api.dto.response.FieldOutboundResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 같은 키의 현장 출고가 겹치거나, 같은 재고를 여러 출고가 동시에 줄일 때를 실제 DB로 검증한다.
 * 요청마다 독립된 트랜잭션이 필요하므로 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class FieldOutboundConcurrencyTest {

    private static final long STEP_TIMEOUT_SECONDS = 10;
    // 커넥션 풀(Hikari 기본 10)을 넘지 않게 한 요청이 커넥션 하나만 쓰는 수로 정한다.
    private static final int REQUEST_COUNT = 10;
    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 사용자 ID
    private static final AtomicLong IDS = new AtomicLong(600_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private FieldOutboundService fieldOutboundService;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StockItemReader stockItemReader;

    private final List<Long> warehouseIds = new ArrayList<>();
    private Warehouse warehouse;
    private AuthenticatedUser user;
    private long firstItemId;
    private long secondItemId;

    @BeforeEach
    void setUp() {
        Warehouse supply = saveWarehouse(hq(code(), "서울 권역 창고"));
        warehouse = saveWarehouse(branch(code(), "강남 지점 창고", supply));
        user = new AuthenticatedUser(IDS.incrementAndGet(), Role.BRANCH_MANAGER, warehouse.getId());
        firstItemId = IDS.incrementAndGet();
        secondItemId = IDS.incrementAndGet();

        given(stockItemReader.readItems(anyCollection())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, ItemResponse> items = new HashMap<>();
            for (Long id : ids) {
                items.put(id, new ItemResponse(id, "SKU-" + id, "브레이크 패드", List.of("브레이크"), null, "EA", 5,
                        1_000L, true));
            }
            return items;
        });
    }

    @AfterEach
    void tearDown() {
        for (Long id : warehouseIds.reversed()) {
            jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
            jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
        }
    }

    private static String code() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private Warehouse saveWarehouse(Warehouse warehouse) {
        Warehouse saved = warehouseRepository.save(warehouse);
        warehouseIds.add(saved.getId());
        return saved;
    }

    private void saveStock(long itemId, long quantity) {
        stockRepository.save(StockFixture.stock(warehouse, itemId, "SKU-" + itemId, quantity));
    }

    private static FieldOutboundLineRequest line(long itemId, long quantity) {
        return new FieldOutboundLineRequest(itemId, quantity, StockInputMethod.BARCODE_SCAN);
    }

    private static FieldOutboundRequest request(FieldOutboundLineRequest... lines) {
        return new FieldOutboundRequest(FieldOutboundReason.REPAIR, null, List.of(lines));
    }

    private long currentQuantity(long itemId) {
        return jdbcTemplate.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM stock_movements m JOIN stocks s ON s.id = m.stock_id
                WHERE s.warehouse_id = ?
                """, Long.class, warehouse.getId());
    }

    @Test
    @DisplayName("같은 키의 같은 출고 10건을 동시에 보내면 원장은 한 벌만 남고 모두 같은 응답을 받는다")
    void registersOnceForConcurrentSameKey() throws Exception {
        saveStock(firstItemId, 20);
        saveStock(secondItemId, 20);
        FieldOutboundRequest request = request(line(firstItemId, 3), line(secondItemId, 2));

        List<Future<FieldOutboundResponse>> futures = runConcurrently(index ->
                () -> fieldOutboundService.register(request, "fo-same", user));

        // 실패한 요청이 있으면 get이 그 예외를 던져 테스트가 실패한다.
        List<FieldOutboundResponse> responses = new ArrayList<>();
        for (Future<FieldOutboundResponse> future : futures) {
            responses.add(future.get(STEP_TIMEOUT_SECONDS, SECONDS));
        }
        FieldOutboundResponse first = responses.getFirst();
        assertThat(responses).allSatisfy(response -> assertThat(response).isEqualTo(first));
        assertThat(currentQuantity(firstItemId)).isEqualTo(17);
        assertThat(currentQuantity(secondItemId)).isEqualTo(18);
        assertThat(movementCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("재고 20에서 3개씩 10건을 동시에 출고하면 6건만 성공하고 잔량은 2다")
    void neverOverdrawsStock() throws Exception {
        saveStock(firstItemId, 20);

        List<Future<FieldOutboundResponse>> futures = runConcurrently(index ->
                () -> fieldOutboundService.register(request(line(firstItemId, 3)), "fo-" + index, user));

        int succeeded = 0;
        int insufficient = 0;
        for (Future<FieldOutboundResponse> future : futures) {
            try {
                future.get(STEP_TIMEOUT_SECONDS, SECONDS);
                succeeded++;
            } catch (ExecutionException exception) {
                assertThat(exception.getCause()).isInstanceOf(InsufficientStockException.class);
                insufficient++;
            }
        }
        assertThat(succeeded).isEqualTo(6);
        assertThat(insufficient).isEqualTo(4);
        assertThat(currentQuantity(firstItemId)).isEqualTo(2);
        assertThat(movementCount()).isEqualTo(6);
    }

    @Test
    @DisplayName("품목 순서를 반대로 섞은 출고가 동시에 들어와도 교착 없이 모두 반영된다")
    void avoidsDeadlockForReversedLineOrder() throws Exception {
        saveStock(firstItemId, 100);
        saveStock(secondItemId, 100);

        List<Future<FieldOutboundResponse>> futures = runConcurrently(index -> () -> fieldOutboundService.register(
                index % 2 == 0
                        ? request(line(firstItemId, 1), line(secondItemId, 1))
                        : request(line(secondItemId, 1), line(firstItemId, 1)),
                "fo-" + index, user));

        for (Future<FieldOutboundResponse> future : futures) {
            future.get(STEP_TIMEOUT_SECONDS, SECONDS);
        }
        assertThat(currentQuantity(firstItemId)).isEqualTo(90);
        assertThat(currentQuantity(secondItemId)).isEqualTo(90);
        assertThat(movementCount()).isEqualTo(20);
    }

    // 모든 요청을 준비시킨 뒤 한 번에 출발시키고, 모두 끝날 때까지 기다린 Future를 돌려준다.
    private List<Future<FieldOutboundResponse>> runConcurrently(IntFunction<Callable<FieldOutboundResponse>> tasks)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(REQUEST_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(REQUEST_COUNT);
        List<Future<FieldOutboundResponse>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < REQUEST_COUNT; index++) {
                Callable<FieldOutboundResponse> task = tasks.apply(index);
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(STEP_TIMEOUT_SECONDS, SECONDS)) {
                        throw new IllegalStateException("시작 신호를 받지 못했다");
                    }
                    return task.call();
                }));
            }
            assertThat(ready.await(STEP_TIMEOUT_SECONDS, SECONDS)).isTrue();
            start.countDown();
        } finally {
            start.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(STEP_TIMEOUT_SECONDS * 3, SECONDS)) {
                executor.shutdownNow();
            }
        }
        return futures;
    }
}
