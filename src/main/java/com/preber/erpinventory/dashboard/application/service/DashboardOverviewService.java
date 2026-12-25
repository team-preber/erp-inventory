package com.preber.erpinventory.dashboard.application.service;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.api.dto.response.DashboardOverviewResponse;
import com.preber.erpinventory.dashboard.exception.DashboardErrorCode;
import com.preber.erpinventory.dashboard.exception.DashboardException;
import com.preber.erpinventory.dashboard.infra.client.procurement.PurchaseOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.procurement.dto.response.PurchaseOrderOverviewResponse;
import com.preber.erpinventory.dashboard.infra.client.sales.SalesOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.sales.dto.response.SalesOrderOverviewResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.application.service.StockService;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

/**
 * 본사 대시보드 KPI를 모은다. 집계 규칙은 각 서비스의 기존 API를 그대로 쓰고 여기서는 응답을 펼치기만 한다.
 * 한 서비스가 실패해도 나머지 KPI는 보여 주도록 실패한 서비스의 값만 null로 두고, 모두 실패하면 503이다.
 * 이 서비스는 트랜잭션을 열지 않는다. 활성 부품 수와 재고 현황은 Inventory DB의 부품 스냅샷으로 집계하고 Item을 호출하지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardOverviewService {

    private final StockService stockService;
    private final PurchaseOrderOverviewClient purchaseOrderOverviewClient;
    private final SalesOrderOverviewClient salesOrderOverviewClient;
    private final ItemSnapshotRepository itemSnapshotRepository;

    // 네 조회를 병렬로 보낸다. 구매 주문과 발주는 Feign으로 부르고, Feign은 실행 스레드의 보안 문맥에서 토큰을 꺼내므로 요청 스레드의 보안 문맥을 작업 스레드에 넘긴다.
    private final ExecutorService executor =
            new DelegatingSecurityContextExecutorService(Executors.newVirtualThreadPerTaskExecutor());

    // 본사 대시보드 KPI 통합 조회 (DA-01)
    public DashboardOverviewResponse getOverview(AuthenticatedUser user) {
        CompletableFuture<Long> activeItemCount = supply(this::readActiveItemCount);
        CompletableFuture<StockOverviewResponse> stock = supply(() -> readStockOverview(user));
        CompletableFuture<PurchaseOrderOverviewResponse> purchaseOrder = supply(this::readPurchaseOrderOverview);
        CompletableFuture<SalesOrderOverviewResponse> salesOrder = supply(this::readSalesOrderOverview);

        Long activeItemCountValue = join(activeItemCount);
        StockOverviewResponse stockValue = join(stock);
        PurchaseOrderOverviewResponse purchaseOrderValue = join(purchaseOrder);
        SalesOrderOverviewResponse salesOrderValue = join(salesOrder);
        if (activeItemCountValue == null && stockValue == null && purchaseOrderValue == null && salesOrderValue == null) {
            throw new DashboardException(DashboardErrorCode.DASHBOARD_SERVICE_UNAVAILABLE);
        }
        return DashboardOverviewResponse.of(activeItemCountValue, stockValue, purchaseOrderValue, salesOrderValue);
    }

    @PreDestroy
    void shutdownExecutor() {
        executor.shutdown();
    }

    private Long readActiveItemCount() {
        try {
            return itemSnapshotRepository.countByActiveTrue();
        } catch (DataAccessException | TransactionException exception) {
            log.warn("대시보드 활성 부품 수 조회에 실패했습니다.", exception);
            return null;
        }
    }

    // 재고 DB 조회가 실패하면 재고 값은 null이다.
    private StockOverviewResponse readStockOverview(AuthenticatedUser user) {
        try {
            return stockService.getOverview(user);
        } catch (DataAccessException | TransactionException exception) {
            log.warn("대시보드 재고 KPI 조회에 실패했습니다.", exception);
            return null;
        }
    }

    private PurchaseOrderOverviewResponse readPurchaseOrderOverview() {
        try {
            PurchaseOrderOverviewResponse response = dataOf(purchaseOrderOverviewClient.getOverview());
            return response == null || !response.hasAllCounts() ? null : response;
        } catch (FeignException exception) {
            log.warn("대시보드 구매 주문 KPI 조회에 실패했습니다.", exception);
            return null;
        } catch (CallNotPermittedException exception) {
            log.warn("대시보드 구매 주문 KPI 조회가 차단됐습니다. reason={}", exception.getMessage());
            return null;
        }
    }

    private SalesOrderOverviewResponse readSalesOrderOverview() {
        try {
            SalesOrderOverviewResponse response = dataOf(salesOrderOverviewClient.getOverview());
            return response == null || !response.hasAllCounts() ? null : response;
        } catch (FeignException exception) {
            log.warn("대시보드 발주 KPI 조회에 실패했습니다.", exception);
            return null;
        } catch (CallNotPermittedException exception) {
            log.warn("대시보드 발주 KPI 조회가 차단됐습니다. reason={}", exception.getMessage());
            return null;
        }
    }

    private static <T> T dataOf(ErpResponse<T> response) {
        return response == null ? null : response.getData();
    }

    private <T> CompletableFuture<T> supply(Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(supplier, executor);
    }

    // 서비스 장애는 각 조회가 null로 바꾸므로 여기까지 온 예외는 원래 예외로 다시 던진다.
    private static <T> T join(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw exception;
        }
    }
}
