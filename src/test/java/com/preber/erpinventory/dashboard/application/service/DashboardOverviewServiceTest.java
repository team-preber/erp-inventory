package com.preber.erpinventory.dashboard.application.service;

import static com.preber.erpinventory.support.CircuitBreakerFixture.callNotPermitted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.api.dto.response.DashboardOverviewResponse;
import com.preber.erpinventory.dashboard.exception.DashboardErrorCode;
import com.preber.erpinventory.dashboard.exception.DashboardException;
import com.preber.erpinventory.dashboard.infra.client.procurement.PurchaseOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.procurement.dto.response.PurchaseOrderOverviewResponse;
import com.preber.erpinventory.dashboard.infra.client.sales.SalesOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.sales.dto.response.SalesOrderOverviewResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.application.service.StockService;
import com.preber.erpinventory.stock.domain.repository.ItemSnapshotRepository;
import feign.FeignException;
import feign.Request;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.CannotCreateTransactionException;

@ExtendWith(MockitoExtension.class)
class DashboardOverviewServiceTest {

    private static final AuthenticatedUser HQ = new AuthenticatedUser(1L, Role.HQ_STAFF, null);

    @Mock
    private StockService stockService;

    @Mock
    private ItemSnapshotRepository itemSnapshotRepository;

    @Mock
    private PurchaseOrderOverviewClient purchaseOrderOverviewClient;

    @Mock
    private SalesOrderOverviewClient salesOrderOverviewClient;

    @InjectMocks
    private DashboardOverviewService service;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static FeignException unavailable(String path) {
        Request request = Request.create(Request.HttpMethod.GET, path, Map.of(), null, StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("getOverview",
                Response.builder().status(503).request(request).headers(Map.of()).build());
    }

    private void givenItem(long activeCount) {
        given(itemSnapshotRepository.countByActiveTrue()).willReturn(activeCount);
    }

    private void givenStock() {
        given(stockService.getOverview(HQ)).willReturn(new StockOverviewResponse(99, 17, 18, 0));
    }

    private void givenPurchaseOrder(PurchaseOrderOverviewResponse response) {
        given(purchaseOrderOverviewClient.getOverview()).willReturn(ErpResponse.ok(response));
    }

    private void givenSalesOrder() {
        given(salesOrderOverviewClient.getOverview())
                .willReturn(ErpResponse.ok(new SalesOrderOverviewResponse(2L, 3L, 2L)));
    }

    @Test
    @DisplayName("네 조회 결과를 펼치고 재고 현황의 부품 종류 수 대신 부품 스냅샷의 전체 활성 부품 수를 쓴다")
    void flattensAllKpis() {
        givenItem(40);
        givenStock();
        givenPurchaseOrder(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
        givenSalesOrder();

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result).isEqualTo(new DashboardOverviewResponse(40L, 17L, 18L, 0L, 2L, 4L, 1L, 2L, 3L, 2L));
    }

    @Test
    @DisplayName("스냅샷 부품 수 집계 실패 시 해당 KPI만 null이다")
    void nullsActiveCountWhenSnapshotQueryFails() {
        given(itemSnapshotRepository.countByActiveTrue()).willThrow(new DataAccessResourceFailureException("DB 조회 실패"));
        givenStock();
        givenPurchaseOrder(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
        givenSalesOrder();

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result).isEqualTo(new DashboardOverviewResponse(null, 17L, 18L, 0L, 2L, 4L, 1L, 2L, 3L, 2L));
    }

    @Test
    @DisplayName("Sales 조회에 실패하면 SO 값만 null이고 나머지는 응답한다")
    void nullsOnlySalesWhenSalesFails() {
        givenItem(40);
        givenStock();
        givenPurchaseOrder(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
        given(salesOrderOverviewClient.getOverview()).willThrow(unavailable("/api/v1/sales-orders/overview"));

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result).isEqualTo(new DashboardOverviewResponse(40L, 17L, 18L, 0L, 2L, 4L, 1L, null, null, null));
    }

    @Test
    @DisplayName("서킷 브레이커가 Procurement와 Sales를 차단하면 PO, SO 값만 null이고 나머지는 응답한다")
    void nullsBlockedServices() {
        givenItem(40);
        givenStock();
        given(purchaseOrderOverviewClient.getOverview()).willThrow(callNotPermitted());
        given(salesOrderOverviewClient.getOverview()).willThrow(callNotPermitted());

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result).isEqualTo(
                new DashboardOverviewResponse(40L, 17L, 18L, 0L, null, null, null, null, null, null));
    }

    @Test
    @DisplayName("재고 DB 조회에 실패하면 재고 값만 null이고 나머지는 응답한다")
    void nullsOnlyStockWhenDatabaseQueryFails() {
        givenItem(40);
        given(stockService.getOverview(HQ)).willThrow(new DataAccessResourceFailureException("DB 조회 실패"));
        givenPurchaseOrder(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
        givenSalesOrder();

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result).isEqualTo(new DashboardOverviewResponse(40L, null, null, null, 2L, 4L, 1L, 2L, 3L, 2L));
    }

    @Test
    @DisplayName("응답 본문이 비어 있으면 그 서비스 조회 실패로 본다")
    void treatsEmptyBodyAsFailure() {
        givenItem(40);
        givenStock();
        given(purchaseOrderOverviewClient.getOverview()).willReturn(null);
        givenSalesOrder();

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result.poDraftCount()).isNull();
        assertThat(result.poConfirmedCount()).isNull();
        assertThat(result.poOverdueCount()).isNull();
        assertThat(result.totalSkuCount()).isEqualTo(40L);
    }

    @Test
    @DisplayName("응답에 쓰는 필드가 하나라도 없으면 0으로 채우지 않고 그 서비스 값을 모두 null로 둔다")
    void treatsMissingFieldAsFailure() {
        givenItem(40);
        givenStock();
        givenPurchaseOrder(new PurchaseOrderOverviewResponse(2L, null, 1L));
        givenSalesOrder();

        DashboardOverviewResponse result = service.getOverview(HQ);

        assertThat(result.poDraftCount()).isNull();
        assertThat(result.poConfirmedCount()).isNull();
        assertThat(result.poOverdueCount()).isNull();
    }

    @Test
    @DisplayName("네 조회가 모두 실패하면 DASHBOARD_SERVICE_UNAVAILABLE이다")
    void throwsWhenAllFail() {
        given(itemSnapshotRepository.countByActiveTrue()).willThrow(new DataAccessResourceFailureException("DB 조회 실패"));
        given(stockService.getOverview(HQ)).willThrow(new DataAccessResourceFailureException("DB 조회 실패"));
        given(purchaseOrderOverviewClient.getOverview()).willThrow(unavailable("/api/v1/purchase-orders/overview"));
        given(salesOrderOverviewClient.getOverview()).willThrow(unavailable("/api/v1/sales-orders/overview"));

        Throwable thrown = catchThrowable(() -> service.getOverview(HQ));

        assertThat(thrown).isInstanceOfSatisfying(DashboardException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(DashboardErrorCode.DASHBOARD_SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("DB 트랜잭션 시작과 나머지 조회가 모두 실패하면 DASHBOARD_SERVICE_UNAVAILABLE이다")
    void throwsWhenTransactionAndOtherServicesFail() {
        given(itemSnapshotRepository.countByActiveTrue()).willThrow(new CannotCreateTransactionException("DB 연결 실패"));
        given(stockService.getOverview(HQ)).willThrow(new CannotCreateTransactionException("DB 연결 실패"));
        given(purchaseOrderOverviewClient.getOverview()).willThrow(unavailable("/api/v1/purchase-orders/overview"));
        given(salesOrderOverviewClient.getOverview()).willThrow(unavailable("/api/v1/sales-orders/overview"));

        Throwable thrown = catchThrowable(() -> service.getOverview(HQ));

        assertThat(thrown).isInstanceOfSatisfying(DashboardException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(DashboardErrorCode.DASHBOARD_SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("병렬 조회 스레드에도 요청 사용자의 인증 정보가 있어 Feign이 토큰을 전달할 수 있다")
    void propagatesSecurityContextToWorkers() {
        Jwt jwt = Jwt.withTokenValue("user-access-token").header("alg", "RS256").subject("1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(jwt);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        List<Authentication> seen = new CopyOnWriteArrayList<>();
        givenItem(40);
        given(purchaseOrderOverviewClient.getOverview()).willAnswer(invocation -> {
            seen.add(SecurityContextHolder.getContext().getAuthentication());
            return ErpResponse.ok(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
        });
        given(salesOrderOverviewClient.getOverview()).willAnswer(invocation -> {
            seen.add(SecurityContextHolder.getContext().getAuthentication());
            return ErpResponse.ok(new SalesOrderOverviewResponse(2L, 3L, 2L));
        });
        givenStock();

        service.getOverview(HQ);

        assertThat(seen).hasSize(2).allSatisfy(seenAuthentication ->
                assertThat(seenAuthentication).isSameAs(authentication));
    }
}
