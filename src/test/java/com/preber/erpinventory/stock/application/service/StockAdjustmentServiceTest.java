package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentType;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockAdjustmentReason;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 재고 조정의 트랜잭션, 멱등 재시도, 버전 충돌을 실제 DB로 검증한다.
 * 요청마다 독립된 트랜잭션이 필요하므로 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class StockAdjustmentServiceTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(7L, Role.ADMIN, null);
    private static final AuthenticatedUser OTHER_ADMIN = new AuthenticatedUser(8L, Role.ADMIN, null);
    // 다른 테스트 데이터와 겹치지 않는 부품 ID
    private static final AtomicLong ITEM_IDS = new AtomicLong(900_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private StockAdjustmentService stockAdjustmentService;

    @Autowired
    private StockRepository stockRepository;

    @MockitoSpyBean
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StockItemReader stockItemReader;

    private final List<Long> warehouseIds = new ArrayList<>();
    private Warehouse warehouse;
    private long itemId;

    @BeforeEach
    void setUp() {
        warehouse = saveWarehouse(true);
        itemId = ITEM_IDS.incrementAndGet();
        givenItem(true);
    }

    @AfterEach
    void tearDown() {
        for (Long id : warehouseIds) {
            jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
            jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
        }
    }

    private Warehouse saveWarehouse(boolean active) {
        Warehouse saved = hq("T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), "서울 창고");
        saved.changeActive(active);
        saved = warehouseRepository.save(saved);
        warehouseIds.add(saved.getId());
        return saved;
    }

    private void givenItem(boolean active) {
        given(stockItemReader.readItem(anyLong())).willAnswer(invocation -> {
            long id = invocation.getArgument(0);
            return new ItemResponse(id, "SKU-" + id, "엔진오일", List.of("엔진"), null, "EA", 50, null, active);
        });
    }

    private StockAdjustmentRequest request(StockAdjustmentType type, long quantity, StockAdjustmentReason reason,
                                           String memo, Long version) {
        return new StockAdjustmentRequest(itemId, warehouse.getId(), type, quantity, reason, memo, version);
    }

    private StockAdjustmentRequest increase(long quantity, Long version) {
        return request(StockAdjustmentType.INCREASE, quantity, StockAdjustmentReason.MISSING_RECEIPT, "입고 누락분", version);
    }

    private StockSummaryResponse adjust(StockAdjustmentRequest request) {
        return stockAdjustmentService.adjust(request, UUID.randomUUID().toString(), ADMIN);
    }

    private Stock currentStock() {
        return stockRepository.findByWarehouse_IdAndItemId(warehouse.getId(), itemId).orElseThrow();
    }

    private List<StockMovement> movements() {
        Long stockId = currentStock().getId();
        return stockMovementRepository.findAll().stream()
                .filter(movement -> movement.getStock().getId().equals(stockId))
                .toList();
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM stock_movements m JOIN stocks s ON s.id = m.stock_id
                WHERE s.warehouse_id = ? AND s.item_id = ?
                """, Long.class, warehouse.getId(), itemId);
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("새 조정")
    class NewAdjustment {

        @Test
        @DisplayName("재고 행이 없으면 버전 없이 만들고 ADJUST 원장과 조정 번호를 남긴다")
        void createsStockAndLedger() {
            StockSummaryResponse response = adjust(increase(30, null));

            Stock stock = currentStock();
            assertThat(stock.getCurrentQuantity()).isEqualTo(30);
            assertThat(response.id()).isEqualTo(stock.getId());
            assertThat(response.currentQuantity()).isEqualTo(30);
            assertThat(response.status()).isEqualTo(StockStatus.LOW);
            assertThat(response.lastAdjustedAt()).isNotNull();
            assertThat(movements()).singleElement().satisfies(movement -> {
                assertThat(movement.getMovementType()).isEqualTo(StockMovementType.ADJUST);
                assertThat(movement.getPreviousQuantity()).isZero();
                assertThat(movement.getDeltaQuantity()).isEqualTo(30);
                assertThat(movement.getNewQuantity()).isEqualTo(30);
                assertThat(movement.getReason()).isEqualTo("MISSING_RECEIPT");
                assertThat(movement.getActorUserId()).isEqualTo(7L);
                assertThat(movement.getReferenceNumber()).matches("ADJ-\\d{4}-\\d{4,}");
                assertThat(movement.getIdempotencyKey()).startsWith("ADJ:");
            });
        }

        @Test
        @DisplayName("기존 재고는 요청 버전이 맞으면 조정하고 버전을 올린다")
        void adjustsExistingStock() {
            adjust(increase(30, null));
            Stock before = currentStock();

            adjust(request(StockAdjustmentType.SET, 12, StockAdjustmentReason.STOCKTAKE, null, before.getVersion()));

            Stock after = currentStock();
            assertThat(after.getCurrentQuantity()).isEqualTo(12);
            assertThat(after.getVersion()).isGreaterThan(before.getVersion());
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("기존 재고에 다른 버전이나 null 버전으로 요청하면 STOCK_VERSION_CONFLICT이고 아무것도 바꾸지 않는다")
        void rejectsStaleVersion() {
            adjust(increase(30, null));
            Long version = currentStock().getVersion();

            assertErrorCode(catchThrowable(() -> adjust(increase(1, version + 1))), StockErrorCode.STOCK_VERSION_CONFLICT);
            assertErrorCode(catchThrowable(() -> adjust(increase(1, null))), StockErrorCode.STOCK_VERSION_CONFLICT);
            assertThat(currentStock().getCurrentQuantity()).isEqualTo(30);
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("재고 행이 없는데 버전을 보내면 STOCK_VERSION_CONFLICT다")
        void rejectsVersionForMissingStock() {
            assertErrorCode(catchThrowable(() -> adjust(increase(1, 0L))), StockErrorCode.STOCK_VERSION_CONFLICT);
            assertThat(stockRepository.findByWarehouse_IdAndItemId(warehouse.getId(), itemId)).isEmpty();
        }

        @Test
        @DisplayName("감소 결과가 음수면 STOCK_QUANTITY_OUT_OF_RANGE이고 원장을 남기지 않는다")
        void rejectsNegativeResult() {
            adjust(increase(5, null));
            Long version = currentStock().getVersion();

            Throwable thrown = catchThrowable(() -> adjust(request(StockAdjustmentType.DECREASE, 6,
                    StockAdjustmentReason.DAMAGE, null, version)));

            assertErrorCode(thrown, StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("재고 행이 없는데 0으로 설정하면 STOCK_ADJUSTMENT_NO_CHANGE이고 재고 행을 만들지 않는다")
        void rejectsNoChangeForMissingStock() {
            Throwable thrown = catchThrowable(() -> adjust(request(StockAdjustmentType.SET, 0,
                    StockAdjustmentReason.STOCKTAKE, null, null)));

            assertErrorCode(thrown, StockErrorCode.STOCK_ADJUSTMENT_NO_CHANGE);
            assertThat(stockRepository.findByWarehouse_IdAndItemId(warehouse.getId(), itemId)).isEmpty();
        }

        @Test
        @DisplayName("증가, 감소 수량이 0이면 Item을 조회하기 전에 STOCK_ADJUSTMENT_QUANTITY_ZERO다")
        void rejectsZeroQuantity() {
            Throwable thrown = catchThrowable(() -> adjust(increase(0, null)));

            assertErrorCode(thrown, StockErrorCode.STOCK_ADJUSTMENT_QUANTITY_ZERO);
            verify(stockItemReader, never()).readItem(anyLong());
        }

        @Test
        @DisplayName("기타 사유에 메모가 없으면 Item을 조회하기 전에 STOCK_ADJUSTMENT_MEMO_REQUIRED다")
        void rejectsMissingMemoForOther() {
            Throwable thrown = catchThrowable(() -> adjust(request(StockAdjustmentType.INCREASE, 1,
                    StockAdjustmentReason.OTHER, " ", null)));

            assertErrorCode(thrown, StockErrorCode.STOCK_ADJUSTMENT_MEMO_REQUIRED);
            verify(stockItemReader, never()).readItem(anyLong());
        }

        @Test
        @DisplayName("비활성 부품이면 STOCK_ITEM_INACTIVE다")
        void rejectsInactiveItem() {
            givenItem(false);

            assertErrorCode(catchThrowable(() -> adjust(increase(1, null))), StockErrorCode.STOCK_ITEM_INACTIVE);
        }

        @Test
        @DisplayName("비활성 창고면 STOCK_WAREHOUSE_INACTIVE, 없는 창고면 WAREHOUSE_NOT_FOUND다")
        void rejectsUnavailableWarehouse() {
            warehouse = saveWarehouse(false);
            assertErrorCode(catchThrowable(() -> adjust(increase(1, null))), StockErrorCode.STOCK_WAREHOUSE_INACTIVE);

            StockAdjustmentRequest missing = new StockAdjustmentRequest(itemId, Long.MAX_VALUE,
                    StockAdjustmentType.INCREASE, 1L, StockAdjustmentReason.DAMAGE, null, null);
            assertErrorCode(catchThrowable(() -> stockAdjustmentService.adjust(missing, "key", ADMIN)),
                    WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("같은 Idempotency-Key 재시도")
    class Replay {

        @Test
        @DisplayName("같은 요청이면 다시 조정하지 않고 최신 재고 요약을 반환한다")
        void replaysSameRequest() {
            String key = UUID.randomUUID().toString();
            StockSummaryResponse first = stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            StockSummaryResponse second = stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            assertThat(second.currentQuantity()).isEqualTo(30);
            assertThat(second.id()).isEqualTo(first.id());
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("그 사이 재고가 바뀌어도 기존 원장 기준으로 같은 요청이면 성공하고 최신 수량을 반환한다")
        void replaysAfterLaterChange() {
            String key = UUID.randomUUID().toString();
            stockAdjustmentService.adjust(increase(30, null), key, ADMIN);
            adjust(increase(5, currentStock().getVersion()));

            StockSummaryResponse replayed = stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            assertThat(replayed.currentQuantity()).isEqualTo(35);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("같은 효과의 다른 조정 방식은 같은 요청으로 본다")
        void treatsSameEffectAsSameRequest() {
            String key = UUID.randomUUID().toString();
            stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            StockSummaryResponse replayed = stockAdjustmentService.adjust(request(StockAdjustmentType.SET, 30,
                    StockAdjustmentReason.MISSING_RECEIPT, "입고 누락분", null), key, ADMIN);

            assertThat(replayed.currentQuantity()).isEqualTo(30);
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("수량, 사유, 메모, 처리자 중 하나라도 다르면 IDEMPOTENCY_KEY_REUSED다")
        void rejectsDifferentRequest() {
            String key = UUID.randomUUID().toString();
            stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            assertErrorCode(catchThrowable(() -> stockAdjustmentService.adjust(increase(31, null), key, ADMIN)),
                    StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            assertErrorCode(catchThrowable(() -> stockAdjustmentService.adjust(request(StockAdjustmentType.INCREASE,
                    30, StockAdjustmentReason.RETURN, "입고 누락분", null), key, ADMIN)), StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            assertErrorCode(catchThrowable(() -> stockAdjustmentService.adjust(request(StockAdjustmentType.INCREASE,
                    30, StockAdjustmentReason.MISSING_RECEIPT, null, null), key, ADMIN)), StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            assertErrorCode(catchThrowable(() -> stockAdjustmentService.adjust(increase(30, null), key, OTHER_ADMIN)),
                    StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("기존 원장에 적용하면 범위를 벗어나는 요청은 IDEMPOTENCY_KEY_REUSED다")
        void rejectsOutOfRangeReplay() {
            String key = UUID.randomUUID().toString();
            stockAdjustmentService.adjust(increase(30, null), key, ADMIN);

            Throwable thrown = catchThrowable(() -> stockAdjustmentService.adjust(request(StockAdjustmentType.DECREASE,
                    1, StockAdjustmentReason.MISSING_RECEIPT, "입고 누락분", null), key, ADMIN));

            assertErrorCode(thrown, StockErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
    }

    @Nested
    @DisplayName("동시 요청")
    class Concurrency {

        private <T> List<Throwable> runTogether(Callable<T> first, Callable<T> second) throws Exception {
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                List<Future<T>> futures = new ArrayList<>();
                for (Callable<T> task : List.of(first, second)) {
                    futures.add(executor.submit(() -> {
                        start.await();
                        return task.call();
                    }));
                }
                start.countDown();
                List<Throwable> failures = new ArrayList<>();
                for (Future<T> future : futures) {
                    try {
                        future.get(10, SECONDS);
                    } catch (java.util.concurrent.ExecutionException exception) {
                        failures.add(exception.getCause());
                    }
                }
                return failures;
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        @DisplayName("같은 버전으로 동시에 조정하면 하나만 반영되고 나머지는 STOCK_VERSION_CONFLICT다")
        void sameVersion() throws Exception {
            adjust(increase(10, null));
            Long version = currentStock().getVersion();

            List<Throwable> failures = runTogether(() -> adjust(increase(1, version)), () -> adjust(increase(2, version)));

            assertThat(failures).singleElement().satisfies(failure ->
                    assertErrorCode(failure, StockErrorCode.STOCK_VERSION_CONFLICT));
            assertThat(currentStock().getCurrentQuantity()).isIn(11L, 12L);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("재고 행이 없는 부품을 동시에 조정하면 하나만 행을 만들고 나머지는 STOCK_VERSION_CONFLICT다")
        void sameNewStock() throws Exception {
            List<Throwable> failures = runTogether(() -> adjust(increase(1, null)), () -> adjust(increase(2, null)));

            assertThat(failures).singleElement().satisfies(failure ->
                    assertErrorCode(failure, StockErrorCode.STOCK_VERSION_CONFLICT));
            assertThat(movementCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("같은 키의 같은 요청이 동시에 오면 둘 다 성공하고 한 번만 조정한다")
        void sameIdempotencyKey() throws Exception {
            adjust(increase(10, null));
            Long version = currentStock().getVersion();
            String key = UUID.randomUUID().toString();

            List<Throwable> failures = runTogether(
                    () -> stockAdjustmentService.adjust(increase(5, version), key, ADMIN),
                    () -> stockAdjustmentService.adjust(increase(5, version), key, ADMIN));

            assertThat(failures).isEmpty();
            assertThat(currentStock().getCurrentQuantity()).isEqualTo(15);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("원장 확인 직후 같은 키의 요청이 커밋해 버전이 바뀌어도 성공하고 한 번만 조정한다")
        void sameIdempotencyKeyCommittedAfterLedgerCheck() throws Exception {
            adjust(increase(10, null));
            Long version = currentStock().getVersion();
            String key = UUID.randomUUID().toString();
            AtomicBoolean interleaved = new AtomicBoolean();
            doAnswer(invocation -> {
                // 리포지토리 스파이는 실제 빈에 위임하는 기본 응답으로 원래 조회를 한다.
                Object found = mockingDetails(stockMovementRepository).getMockCreationSettings()
                        .getDefaultAnswer().answer(invocation);
                if (interleaved.compareAndSet(false, true)) {
                    ExecutorService other = Executors.newSingleThreadExecutor();
                    try {
                        other.submit(() -> stockAdjustmentService.adjust(increase(5, version), key, ADMIN)).get(10, SECONDS);
                    } finally {
                        other.shutdownNow();
                    }
                }
                return found;
            }).when(stockMovementRepository).findWithStockByIdempotencyKey(eq("ADJ:" + key));

            StockSummaryResponse response = stockAdjustmentService.adjust(increase(5, version), key, ADMIN);

            assertThat(response.currentQuantity()).isEqualTo(15);
            assertThat(movementCount()).isEqualTo(2);
            assertThat(interleaved).isTrue();
        }
    }
}
