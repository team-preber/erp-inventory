package com.preber.erpinventory.warehouse.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.exception.ErrorCode;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseCreateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseUpdateRequest;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.infra.client.procurement.ProcurementClient;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 창고나 같은 공급 HQ를 바꾸는 요청이 겹쳐도 변경이 사라지거나 창고 규칙이 깨지지 않는지 검증한다.
 * 첫 요청을 커밋 전에 멈춰 두고, 두 번째 요청이 행 락을 기다리는 것을 확인한 뒤 첫 요청을 커밋해 두 번째 요청의 결과를 본다.
 * 락이 없으면 두 번째 요청이 기다리지 않으므로 테스트가 매번 실패한다.
 * 요청마다 독립된 트랜잭션이 필요하므로 테스트 트랜잭션을 쓰지 않고, 만든 창고는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class WarehouseServiceConcurrencyTest {

    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final long STEP_TIMEOUT_SECONDS = 10;

    @Autowired
    private WarehouseService warehouseService;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ProcurementClient procurementClient;

    private final List<Long> createdIds = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
        given(procurementClient.getInProgress(anyLong()))
                .willReturn(ErpResponse.ok(new PurchaseOrderInProgressResponse(1L, false)));
    }

    @AfterEach
    void tearDown() {
        deleteCreated();
    }

    @Nested
    @DisplayName("같은 창고의 정보 수정과 비활성화")
    class UpdateAndStatusChange {

        @Test
        @DisplayName("비활성화 중에 수정하면 기다렸다가 수정하고, 비활성 상태가 유지된다")
        void updateWaitsForDeactivation() throws Exception {
            Warehouse target = save(branch(uniqueCode(), "BEFORE", save(hq(uniqueCode(), "SUPPLY"))));

            Throwable failure = runWhileHolding(() -> deactivate(target), () -> rename(target, "AFTER"));

            assertThat(failure).isNull();
            Warehouse result = reload(target);
            assertThat(result.getName()).isEqualTo("AFTER");
            assertThat(result.isActive()).isFalse();
        }

        @Test
        @DisplayName("수정 중에 비활성화하면 기다렸다가 비활성화하고, 수정한 이름이 유지된다")
        void deactivationWaitsForUpdate() throws Exception {
            Warehouse target = save(branch(uniqueCode(), "BEFORE", save(hq(uniqueCode(), "SUPPLY"))));

            Throwable failure = runWhileHolding(() -> rename(target, "AFTER"), () -> deactivate(target));

            assertThat(failure).isNull();
            Warehouse result = reload(target);
            assertThat(result.getName()).isEqualTo("AFTER");
            assertThat(result.isActive()).isFalse();
        }
    }

    @Nested
    @DisplayName("활성 HQ 두 개의 비활성화")
    class TwoHqDeactivations {

        @Test
        @DisplayName("한 HQ의 비활성화 중에 다른 HQ를 비활성화하면 기다렸다가 마지막 활성 HQ라 실패한다")
        void secondDeactivationWaitsAndFailsAsLastActiveHq() throws Exception {
            assertThat(activeHqCount()).as("다른 테스트가 남긴 활성 HQ가 없어야 한다").isZero();
            Warehouse first = save(hq(uniqueCode(), "FIRST"));
            Warehouse second = save(hq(uniqueCode(), "SECOND"));

            Throwable failure = runWhileHolding(() -> deactivate(first), () -> deactivate(second));

            assertErrorCode(failure, WarehouseErrorCode.LAST_ACTIVE_HQ_WAREHOUSE);
            assertThat(reload(second).isActive()).isTrue();
            assertThat(activeHqCount()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("HQ 비활성화와 그 HQ 담당 지점의 재활성화")
    class HqDeactivationAndBranchReactivation {

        @Test
        @DisplayName("HQ 비활성화 중에 지점을 재활성화하면 기다렸다가 공급 HQ가 비활성이라 실패한다")
        void branchReactivationWaitsForHqDeactivation() throws Exception {
            save(hq(uniqueCode(), "OTHER"));
            Warehouse supply = save(hq(uniqueCode(), "SUPPLY"));
            Warehouse target = save(inactiveBranch(supply));

            Throwable failure = runWhileHolding(() -> deactivate(supply), () -> activate(target));

            assertErrorCode(failure, WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
            assertThat(reload(supply).isActive()).isFalse();
            assertThat(reload(target).isActive()).isFalse();
        }

        @Test
        @DisplayName("지점 재활성화 중에 HQ를 비활성화하면 기다렸다가 활성 지점이 있어 실패한다")
        void hqDeactivationWaitsForBranchReactivation() throws Exception {
            save(hq(uniqueCode(), "OTHER"));
            Warehouse supply = save(hq(uniqueCode(), "SUPPLY"));
            Warehouse target = save(inactiveBranch(supply));

            Throwable failure = runWhileHolding(() -> activate(target), () -> deactivate(supply));

            assertErrorCode(failure, WarehouseErrorCode.WAREHOUSE_HAS_ACTIVE_BRANCHES);
            assertThat(reload(supply).isActive()).isTrue();
            assertThat(reload(target).isActive()).isTrue();
        }
    }

    @Nested
    @DisplayName("HQ 비활성화와 그 HQ를 담당 공급 창고로 하는 지점 등록")
    class HqDeactivationAndBranchCreation {

        @Test
        @DisplayName("HQ 비활성화 중에 지점을 등록하면 기다렸다가 공급 HQ가 비활성이라 실패한다")
        void branchCreationWaitsForHqDeactivation() throws Exception {
            save(hq(uniqueCode(), "OTHER"));
            Warehouse supply = save(hq(uniqueCode(), "SUPPLY"));

            Throwable failure = runWhileHolding(() -> deactivate(supply), () -> createBranch(supply));

            assertErrorCode(failure, WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE);
            assertThat(reload(supply).isActive()).isFalse();
            assertThat(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(supply.getId())).isFalse();
        }

        @Test
        @DisplayName("지점 등록 중에 HQ를 비활성화하면 기다렸다가 활성 지점이 있어 실패한다")
        void hqDeactivationWaitsForBranchCreation() throws Exception {
            save(hq(uniqueCode(), "OTHER"));
            Warehouse supply = save(hq(uniqueCode(), "SUPPLY"));

            Throwable failure = runWhileHolding(() -> createBranch(supply), () -> deactivate(supply));

            assertErrorCode(failure, WarehouseErrorCode.WAREHOUSE_HAS_ACTIVE_BRANCHES);
            assertThat(reload(supply).isActive()).isTrue();
            assertThat(warehouseRepository.existsBySupplyWarehouse_IdAndActiveTrue(supply.getId())).isTrue();
        }
    }

    @Nested
    @DisplayName("잘못된 공급 창고를 지정한 HQ 수정")
    class InvalidSupplyForHq {

        // HQ 상태 변경은 HQ를 id 순서로 잠그는데, 공급 창고를 잠근 뒤 관계를 검증하면 HQ B, HQ A 순서로 잠가 교착할 수 있다.
        @Test
        @DisplayName("공급 창고로 지정한 HQ가 잠겨 있어도 기다리지 않고 INVALID_SUPPLY_WAREHOUSE로 실패한다")
        void rejectsWithoutWaitingForSupplyLock() throws Exception {
            Warehouse locked = save(hq(uniqueCode(), "LOCKED"));
            Warehouse target = save(hq(uniqueCode(), "TARGET"));

            Throwable failure = runWithoutWaitingFor(() -> rename(locked, "LOCKED AFTER"),
                    () -> warehouseService.updateWarehouse(target.getId(),
                            new WarehouseUpdateRequest("TARGET", locked.getId(), null)));

            assertErrorCode(failure, WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
            assertThat(reload(target).getSupplyWarehouse()).isNull();
        }
    }

    // first의 트랜잭션을 커밋하지 않고 붙잡아 둔 채 second를 시작한다.
    // second가 행 락을 기다리는 것을 확인한 뒤 first를 커밋하고, second의 실패(성공이면 null)를 돌려준다.
    // 트랜잭션 간 경합을 확실하게 제어하기 위해 사용한다.
    private Throwable runWhileHolding(Runnable first, Runnable second) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Started<?> holder = startHolding(executor, first, release);
            Started<Throwable> waiter = startWaiter(executor, second);

            // 핵심 검증: second가 다른 세션이 아니라 first의 트랜잭션 때문에 기다리는지 확인한다.
            // 락이 없으면 second가 기다리지 않고 끝나므로, failFast로 제한 시간을 채우지 않고 바로 실패한다.
            await().atMost(LOCK_WAIT_TIMEOUT)
                    .failFast("두 번째 요청이 첫 요청을 기다리지 않고 끝났다", waiter.future()::isDone)
                    .until(() -> isBlockedBy(waiter.pid(), holder.pid()));

            // first를 커밋하면 second가 깨어나 최신 상태로 다시 검증한다.
            release.countDown();
            holder.future().get(STEP_TIMEOUT_SECONDS, SECONDS);
            return waiter.future().get(STEP_TIMEOUT_SECONDS, SECONDS);
        } finally {
            releaseAndShutdown(release, executor);
        }
    }

    // first의 트랜잭션을 커밋하지 않고 붙잡아 둔 동안 second가 끝나는지 확인하고, second의 실패(성공이면 null)를 돌려준다.
    // second가 first의 락을 기다리면 failFast로 바로 실패한다.
    private Throwable runWithoutWaitingFor(Runnable first, Runnable second) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Started<?> holder = startHolding(executor, first, release);
            Started<Throwable> waiter = startWaiter(executor, second);

            await().atMost(LOCK_WAIT_TIMEOUT)
                    .failFast("두 번째 요청이 첫 요청의 락을 기다렸다", () -> isBlockedBy(waiter.pid(), holder.pid()))
                    .until(waiter.future()::isDone);
            Throwable failure = waiter.future().get();

            release.countDown();
            holder.future().get(STEP_TIMEOUT_SECONDS, SECONDS);
            return failure;
        } finally {
            releaseAndShutdown(release, executor);
        }
    }

    // 서비스의 @Transactional은 바깥 트랜잭션에 합류하므로, first가 잡은 락은 release될 때까지 커밋되지 않고 유지된다.
    // 트랜잭션 시작부터 커밋까지의 실패를 ready로 넘겨, 메인 스레드가 타임아웃까지 기다리지 않고 바로 실패하게 한다.
    private Started<?> startHolding(ExecutorService executor, Runnable first, CountDownLatch release)
            throws Exception {
        CompletableFuture<Integer> ready = new CompletableFuture<>();
        Future<?> future = executor.submit(() -> {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    int pid = currentPid();
                    first.run();
                    ready.complete(pid);
                    awaitRelease(release);
                });
            } catch (RuntimeException | Error failure) {
                ready.completeExceptionally(failure);
                throw failure;
            }
        });
        return new Started<>(future, ready.get(STEP_TIMEOUT_SECONDS, SECONDS));
    }

    // second의 실패는 검증 대상이므로 던지지 않고 결과로 돌려준다.
    // pid는 second를 실행하기 전에 알려야, second가 락에서 멈춘 동안 메인 스레드가 대기 상태를 조회할 수 있다.
    private Started<Throwable> startWaiter(ExecutorService executor, Runnable second) throws Exception {
        CompletableFuture<Integer> ready = new CompletableFuture<>();
        Future<Throwable> future = executor.submit(() -> {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    ready.complete(currentPid());
                    second.run();
                });
                return null;
            } catch (RuntimeException failure) {
                ready.completeExceptionally(failure);
                return failure;
            } catch (Error failure) {
                ready.completeExceptionally(failure);
                throw failure;
            }
        });
        return new Started<>(future, ready.get(STEP_TIMEOUT_SECONDS, SECONDS));
    }

    // 검증이 실패해도 first를 풀고 두 스레드가 끝날 때까지 기다린다.
    // 실행 중인 요청이 남은 채 @AfterEach 정리가 시작되면 정리가 락에 막히거나 데이터가 남는다.
    // 여기서 단언하면 try에서 난 원래 실패가 가려지므로 종료만 시도한다.
    private static void releaseAndShutdown(CountDownLatch release, ExecutorService executor) throws InterruptedException {
        release.countDown();
        executor.shutdown();
        if (!executor.awaitTermination(STEP_TIMEOUT_SECONDS, SECONDS)) {
            executor.shutdownNow();
        }
    }

    private record Started<T>(Future<T> future, int pid) {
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

    // pg_blocking_pids는 waiterPid의 락 대기를 막고 있는 세션 pid 목록이다.
    private boolean isBlockedBy(int waiterPid, int holderPid) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holderPid, waiterPid));
    }

    private void deactivate(Warehouse warehouse) {
        warehouseService.changeWarehouseStatus(warehouse.getId(), new WarehouseStatusUpdateRequest(false));
    }

    private void activate(Warehouse warehouse) {
        warehouseService.changeWarehouseStatus(warehouse.getId(), new WarehouseStatusUpdateRequest(true));
    }

    private void rename(Warehouse warehouse, String name) {
        warehouseService.updateWarehouse(warehouse.getId(), new WarehouseUpdateRequest(name, null, "새 주소"));
    }

    private void createBranch(Warehouse supply) {
        createdIds.add(warehouseService.createWarehouse(
                new WarehouseCreateRequest("NEW BRANCH", WarehouseType.BRANCH, supply.getId(), null)).id());
    }

    private static Warehouse inactiveBranch(Warehouse supply) {
        Warehouse branch = branch(uniqueCode(), "BRANCH", supply);
        branch.changeActive(false);
        return branch;
    }

    private Warehouse reload(Warehouse warehouse) {
        return warehouseRepository.findById(warehouse.getId()).orElseThrow();
    }

    private long activeHqCount() {
        return warehouseRepository.findAll().stream()
                .filter(warehouse -> warehouse.isHq() && warehouse.isActive())
                .count();
    }

    private static void assertErrorCode(Throwable failure, ErrorCode expected) {
        assertThat(failure).isInstanceOf(BusinessException.class);
        assertThat(((BusinessException) failure).getErrorCode()).isEqualTo(expected);
    }

    private Warehouse save(Warehouse warehouse) {
        Warehouse saved = warehouseRepository.save(warehouse);
        createdIds.add(saved.getId());
        return saved;
    }

    // 지점이 HQ를 참조하므로 지점부터 지운다.
    private void deleteCreated() {
        List<Warehouse> created = warehouseRepository.findAllById(createdIds);
        warehouseRepository.deleteAll(created.stream().filter(warehouse -> !warehouse.isHq()).toList());
        warehouseRepository.deleteAll(created.stream().filter(Warehouse::isHq).toList());
        createdIds.clear();
    }

    private static String uniqueCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
