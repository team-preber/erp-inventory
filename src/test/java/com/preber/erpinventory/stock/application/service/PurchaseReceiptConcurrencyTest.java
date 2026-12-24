package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static java.util.concurrent.TimeUnit.SECONDS;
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
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentType;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.StockAdjustmentReason;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 구매 주문의 입고가 겹치거나, 입고와 수동 조정이 같은 재고 행을 함께 만들 때를 실제 DB로 검증한다.
 * 요청마다 독립된 트랜잭션이 필요하므로 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class PurchaseReceiptConcurrencyTest {

    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final long STEP_TIMEOUT_SECONDS = 10;
    // 커넥션 풀(Hikari 기본 10)을 넘지 않게 한 요청이 커넥션 하나만 쓰는 수로 정한다.
    private static final int REQUEST_COUNT = 10;
    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(7L, Role.ADMIN, null);
    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 주문 ID
    private static final AtomicLong IDS = new AtomicLong(800_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private PurchaseReceiptService purchaseReceiptService;

    @Autowired
    private StockAdjustmentService stockAdjustmentService;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StockItemReader stockItemReader;

    private Warehouse warehouse;
    private long existingItemId;
    private long newItemId;
    private long purchaseOrderId;

    @BeforeEach
    void setUp() {
        warehouse = warehouseRepository.save(hq("T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), "서울 창고"));
        existingItemId = IDS.incrementAndGet();
        newItemId = IDS.incrementAndGet();
        purchaseOrderId = IDS.incrementAndGet();
        stockRepository.save(StockFixture.stock(warehouse, existingItemId, "SKU-" + existingItemId, 12));

        given(stockItemReader.readItems(anyCollection())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, ItemResponse> items = new HashMap<>();
            for (Long id : ids) {
                items.put(id, item(id));
            }
            return items;
        });
        given(stockItemReader.readItem(anyLong())).willAnswer(invocation -> item(invocation.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        Long id = warehouse.getId();
        jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
        jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
        jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
    }

    private static ItemResponse item(long id) {
        return new ItemResponse(id, "SKU-" + id, "엔진오일", List.of("엔진"), null, "EA", 10, null, true);
    }

    private PurchaseReceiptRequest receipt() {
        return new PurchaseReceiptRequest(purchaseOrderId, "PO-2026-0001", warehouse.getId(), 7L, "1차 입고", List.of(
                new PurchaseReceiptLineRequest(1, existingItemId, 200L),
                new PurchaseReceiptLineRequest(2, newItemId, 50L)));
    }

    private long currentQuantity(long itemId) {
        return jdbcTemplate.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long stockRowCount(long itemId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long inboundCount() {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM stock_movements
                WHERE reference_type = 'PURCHASE_ORDER' AND reference_id = ? AND movement_type = 'INBOUND'
                """, Long.class, purchaseOrderId);
    }

    @Test
    @DisplayName("같은 입고 요청 10개를 동시에 보내면 모두 같은 응답을 받고 재고는 한 번만 늘며 원장은 라인 수만큼이다")
    void appliesOnceForConcurrentSameRequests() throws Exception {
        PurchaseReceiptRequest request = receipt();
        CountDownLatch ready = new CountDownLatch(REQUEST_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(REQUEST_COUNT);
        List<Future<PurchaseReceiptResponse>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < REQUEST_COUNT; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(STEP_TIMEOUT_SECONDS, SECONDS)) {
                        throw new IllegalStateException("시작 신호를 받지 못했다");
                    }
                    return purchaseReceiptService.applyPurchaseReceipt(request);
                }));
            }
            assertThat(ready.await(STEP_TIMEOUT_SECONDS, SECONDS)).isTrue();
            start.countDown();

            // 실패한 요청이 있으면 get이 그 예외를 던져 테스트가 실패한다.
            List<PurchaseReceiptResponse> responses = new ArrayList<>();
            for (Future<PurchaseReceiptResponse> future : futures) {
                responses.add(future.get(STEP_TIMEOUT_SECONDS * 3, SECONDS));
            }

            PurchaseReceiptResponse first = responses.getFirst();
            assertThat(responses).allSatisfy(response -> assertThat(response).isEqualTo(first));
            assertThat(first.received()).isTrue();
            assertThat(first.movements()).containsExactly(
                    new PurchaseReceiptMovementResponse(1, existingItemId, 200, 12, 212),
                    new PurchaseReceiptMovementResponse(2, newItemId, 50, 0, 50));
            assertThat(currentQuantity(existingItemId)).isEqualTo(212);
            assertThat(currentQuantity(newItemId)).isEqualTo(50);
            assertThat(stockRowCount(newItemId)).isEqualTo(1);
            assertThat(inboundCount()).isEqualTo(2);
        } finally {
            start.countDown();
            shutdown(executor);
        }
    }

    @Test
    @DisplayName("같은 주문의 입고가 반영 중이면 다음 요청은 기다렸다가 처음 반영한 결과를 그대로 받는다")
    void secondRequestWaitsAndReplays() throws Exception {
        PurchaseReceiptRequest request = receipt();
        CompletableFuture<PurchaseReceiptResponse> firstResponse = new CompletableFuture<>();

        Future<PurchaseReceiptResponse> second = runWhileHolding(
                () -> firstResponse.complete(purchaseReceiptService.applyPurchaseReceipt(request)),
                () -> purchaseReceiptService.applyPurchaseReceipt(request));

        PurchaseReceiptResponse replayed = second.get(STEP_TIMEOUT_SECONDS, SECONDS);
        assertThat(replayed).isEqualTo(firstResponse.get(STEP_TIMEOUT_SECONDS, SECONDS));
        assertThat(currentQuantity(existingItemId)).isEqualTo(212);
        assertThat(currentQuantity(newItemId)).isEqualTo(50);
        assertThat(inboundCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("수동 조정이 같은 재고 행을 만드는 중이면 입고는 기다렸다가 그 행에 다시 반영해 성공한다")
    void receiptRetriesAfterAdjustmentCreatesStockRow() throws Exception {
        StockAdjustmentRequest adjustment = new StockAdjustmentRequest(newItemId, warehouse.getId(),
                StockAdjustmentType.INCREASE, 30L, StockAdjustmentReason.MISSING_RECEIPT, "입고 누락분", null);

        Future<PurchaseReceiptResponse> receipt = runWhileHolding(
                () -> stockAdjustmentService.adjust(adjustment, UUID.randomUUID().toString(), ADMIN),
                () -> purchaseReceiptService.applyPurchaseReceipt(receipt()));

        PurchaseReceiptResponse response = receipt.get(STEP_TIMEOUT_SECONDS, SECONDS);
        assertThat(response.movements()).containsExactly(
                new PurchaseReceiptMovementResponse(1, existingItemId, 200, 12, 212),
                new PurchaseReceiptMovementResponse(2, newItemId, 50, 30, 80));
        assertThat(currentQuantity(newItemId)).isEqualTo(80);
        assertThat(stockRowCount(newItemId)).isEqualTo(1);
        assertThat(inboundCount()).isEqualTo(2);
    }

    // first의 트랜잭션을 커밋하지 않고 붙잡아 둔 채 second를 시작하고, second가 first 때문에 기다리는 것을 확인한 뒤 first를 커밋한다.
    // second는 서비스가 연 트랜잭션이 롤백되고 다시 시도하는 흐름까지 그대로 타야 하므로 바깥 트랜잭션 없이 실행한다.
    // 그래서 second의 pid를 미리 알 수 없어, first의 pid 때문에 막힌 세션이 생기는지로 대기를 확인한다.
    private Future<PurchaseReceiptResponse> runWhileHolding(Runnable first,
                                                            Callable<PurchaseReceiptResponse> second)
            throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Integer> holderPid = new CompletableFuture<>();
            Future<?> holder = executor.submit(() -> {
                try {
                    transactionTemplate.executeWithoutResult(status -> {
                        int pid = currentPid();
                        first.run();
                        holderPid.complete(pid);
                        awaitRelease(release);
                    });
                } catch (RuntimeException | Error failure) {
                    holderPid.completeExceptionally(failure);
                    throw failure;
                }
            });
            int pid = holderPid.get(STEP_TIMEOUT_SECONDS, SECONDS);

            Future<PurchaseReceiptResponse> waiter = executor.submit(second);
            await().atMost(LOCK_WAIT_TIMEOUT)
                    .failFast("두 번째 요청이 첫 요청을 기다리지 않고 끝났다", waiter::isDone)
                    .until(() -> isAnyBlockedBy(pid));

            release.countDown();
            holder.get(STEP_TIMEOUT_SECONDS, SECONDS);
            waiter.get(STEP_TIMEOUT_SECONDS, SECONDS);
            return waiter;
        } finally {
            release.countDown();
            shutdown(executor);
        }
    }

    // 검증이 실패해도 작업 스레드가 끝날 때까지 기다린다. 실행 중인 요청이 남은 채 정리가 시작되면 정리가 락에 막힌다.
    private static void shutdown(ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(STEP_TIMEOUT_SECONDS * 3, SECONDS)) {
            executor.shutdownNow();
        }
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            if (!release.await(STEP_TIMEOUT_SECONDS * 3, SECONDS)) {
                throw new IllegalStateException("첫 요청을 풀어 주지 않았다");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // 트랜잭션 안에서 부르면 서비스와 같은 커넥션의 pid가 나온다.
    private int currentPid() {
        return jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    // holderPid가 막고 있는 세션이 있는지 본다. 이 테스트에서 first 뒤에 실행 중인 요청은 second뿐이다.
    private boolean isAnyBlockedBy(int holderPid) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid)))",
                Boolean.class, holderPid));
    }
}
