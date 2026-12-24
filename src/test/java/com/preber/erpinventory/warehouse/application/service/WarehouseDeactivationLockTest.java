package com.preber.erpinventory.warehouse.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.redis.lock.DistributedLock;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import com.preber.erpinventory.warehouse.infra.client.procurement.ProcurementClient;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * HQ 비활성화가 Procurement의 구매 주문 등록과 실제 Redis 락으로 직렬화되는지 검증한다.
 * 구매 주문 등록은 같은 키의 락을 잡는 작업으로 대신한다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
@Import(WarehouseDeactivationLockTest.WarehouseLockHolder.class)
class WarehouseDeactivationLockTest {

    // 락 대기 시간(3초)보다 짧아야 대기 중에 풀어 줄 수 있다.
    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(2);
    private static final long STEP_TIMEOUT_SECONDS = 10;

    @Autowired
    private WarehouseStatusChangeService warehouseStatusChangeService;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private WarehouseLockHolder warehouseLockHolder;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockitoBean
    private ProcurementClient procurementClient;

    private Warehouse other;
    private Warehouse target;

    @BeforeEach
    void setUp() {
        other = warehouseRepository.save(hq(uniqueCode(), "OTHER"));
        target = warehouseRepository.save(hq(uniqueCode(), "TARGET"));
    }

    @AfterEach
    void tearDown() {
        warehouseRepository.deleteAllById(List.of(other.getId(), target.getId()));
    }

    @Test
    @DisplayName("구매 주문 등록 중에 비활성화하면 기다렸다가 새 주문이 있어 실패한다")
    void deactivationWaitsForOrderCreation() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean ordered = new AtomicBoolean();
        given(procurementClient.getInProgress(target.getId())).willAnswer(invocation -> inProgress(ordered.get()));

        Throwable failure = runWhileHolding(() -> warehouseLockHolder.run(target.getId(), () -> {
            locked.countDown();
            awaitRelease(release);
            ordered.set(true);
        }), locked, release, this::deactivate);

        assertThat(failure).isInstanceOf(WarehouseException.class)
                .extracting("errorCode").isEqualTo(WarehouseErrorCode.WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS);
        assertThat(isTargetActive()).isTrue();
    }

    @Test
    @DisplayName("비활성화 중에 구매 주문을 등록하면 커밋까지 기다려 비활성 상태를 본다")
    void orderCreationWaitsForDeactivationCommit() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean activeSeenByOrder = new AtomicBoolean(true);
        given(procurementClient.getInProgress(target.getId())).willAnswer(invocation -> {
            locked.countDown();
            awaitRelease(release);
            return inProgress(false);
        });

        Throwable failure = runWhileHolding(this::deactivate, locked, release,
                () -> warehouseLockHolder.run(target.getId(), () -> {
                    activeSeenByOrder.set(isTargetActive());
                }));

        assertThat(failure).isNull();
        assertThat(activeSeenByOrder).isFalse();
    }

    private void deactivate() {
        warehouseStatusChangeService.changeWarehouseStatus(target.getId(), new WarehouseStatusUpdateRequest(false));
    }

    private boolean isTargetActive() {
        return warehouseRepository.findById(target.getId()).orElseThrow().isActive();
    }

    // 구현의 상수를 쓰지 않고 Procurement와 약속한 키를 그대로 적는다.
    private String lockKey() {
        return "erp-inventory:lock:warehouse:" + target.getId();
    }

    private ErpResponse<PurchaseOrderInProgressResponse> inProgress(boolean exists) {
        return ErpResponse.ok(new PurchaseOrderInProgressResponse(target.getId(), exists));
    }

    private static String uniqueCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    // first가 창고 락을 잡고 멈춘 동안 second를 시작한다. second가 같은 Redis 락을 기다리는 것을 확인한 뒤 first를 풀고,
    // second의 실패(성공이면 null)를 돌려준다. 키가 다르거나 락이 없으면 second가 기다리지 않으므로 바로 실패한다.
    private Throwable runWhileHolding(Runnable first, CountDownLatch firstLocked, CountDownLatch release,
                                      Runnable second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> holder = executor.submit(first);
            assertThat(firstLocked.await(STEP_TIMEOUT_SECONDS, SECONDS)).as("첫 요청이 락을 잡았다").isTrue();
            Future<Throwable> waiter = executor.submit(() -> {
                try {
                    second.run();
                    return null;
                } catch (RuntimeException failure) {
                    return failure;
                }
            });

            await().atMost(LOCK_WAIT_TIMEOUT).pollInterval(Duration.ofMillis(20))
                    .failFast("두 번째 요청이 첫 요청을 기다리지 않고 끝났다", waiter::isDone)
                    .until(this::hasLockWaiter);

            release.countDown();
            holder.get(STEP_TIMEOUT_SECONDS, SECONDS);
            return waiter.get(STEP_TIMEOUT_SECONDS, SECONDS);
        } finally {
            release.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(STEP_TIMEOUT_SECONDS, SECONDS)) {
                executor.shutdownNow();
            }
        }
    }

    // Redisson은 락을 기다리는 동안 해제 알림 채널을 구독한다.
    private boolean hasLockWaiter() {
        Long subscribers = stringRedisTemplate.execute(
                RedisScript.of("return redis.call('PUBSUB', 'NUMSUB', ARGV[1])[2]", Long.class),
                List.of(), "redisson_lock__channel:{" + lockKey() + "}");
        return subscribers != null && subscribers > 0;
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            if (!release.await(STEP_TIMEOUT_SECONDS, SECONDS)) {
                throw new IllegalStateException("첫 요청을 풀어 주지 않았다");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // 상대 서비스를 대신해 같은 키의 락을 잡고 작업을 실행한다. 프록시를 거치도록 별도 빈으로 둔다.
    static class WarehouseLockHolder {

        @DistributedLock(key = "'erp-inventory:lock:warehouse:' + #warehouseId", waitTime = 3)
        public void run(Long warehouseId, Runnable action) {
            action.run();
        }
    }
}
