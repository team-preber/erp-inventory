package com.preber.erpinventory.dashboard.infra.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpinventory.dashboard.infra.client.item.ItemCountClient;
import com.preber.erpinventory.dashboard.infra.client.item.dto.response.ItemActiveCountResponse;
import com.preber.erpinventory.dashboard.infra.client.procurement.PurchaseOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.procurement.dto.response.PurchaseOrderOverviewResponse;
import com.preber.erpinventory.dashboard.infra.client.sales.SalesOrderOverviewClient;
import com.preber.erpinventory.dashboard.infra.client.sales.dto.response.SalesOrderOverviewResponse;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 대시보드가 쓰는 Item, Procurement, Sales 호출을 로컬 HTTP 서버로 검증한다.
 * 요청 경로, 쿼리 없음, 토큰 전달과 응답 본문 변환을 실제 OpenFeign 설정으로 확인한다.
 * 같은 서비스 이름의 기존 클라이언트와 함께 컨텍스트가 뜨는지도 이 테스트가 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnablePostgresTestContainer
class DashboardClientTest {

    private static HttpServer server;
    private static final AtomicReference<URI> requestUri = new AtomicReference<>();
    private static final AtomicReference<String> authorization = new AtomicReference<>();
    private static final AtomicReference<String> responseBody = new AtomicReference<>();

    @Autowired
    private ItemCountClient itemCountClient;

    @Autowired
    private PurchaseOrderOverviewClient purchaseOrderOverviewClient;

    @Autowired
    private SalesOrderOverviewClient salesOrderOverviewClient;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requestUri.set(exchange.getRequestURI());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @DynamicPropertySource
    static void clientUrls(DynamicPropertyRegistry registry) {
        String url = "http://localhost:" + server.getAddress().getPort();
        registry.add("erp.clients.item.url", () -> url);
        registry.add("erp.clients.procurement.url", () -> url);
        registry.add("erp.clients.sales.url", () -> url);
    }

    @BeforeEach
    void setUp() {
        requestUri.set(null);
        authorization.set(null);
        Jwt jwt = Jwt.withTokenValue("user-access-token").header("alg", "RS256").subject("1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Item 활성 부품 수 내부 API를 토큰과 함께 부르고 개수를 읽는다")
    void countsActiveItems() {
        responseBody.set("""
                {"status": 200, "data": {"activeCount": 40}}
                """);

        ItemActiveCountResponse response = itemCountClient.countActiveItems().getData();

        assertThat(requestUri.get().getPath()).isEqualTo("/internal/v1/items/active-count");
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response).isEqualTo(new ItemActiveCountResponse(40L));
    }

    @Test
    @DisplayName("PO-02를 기간 없이 부르고 쓰는 값만 읽는다")
    void getsPurchaseOrderOverviewWithoutPeriod() {
        responseBody.set("""
                {"status": 200, "data": {"totalCount": 9, "draftCount": 2, "confirmedCount": 4, "overdueCount": 1}}
                """);

        PurchaseOrderOverviewResponse response = purchaseOrderOverviewClient.getOverview().getData();

        assertThat(requestUri.get().getPath()).isEqualTo("/api/v1/purchase-orders/overview");
        assertThat(requestUri.get().getQuery()).isNull();
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response).isEqualTo(new PurchaseOrderOverviewResponse(2L, 4L, 1L));
    }

    @Test
    @DisplayName("PO-02 응답에 필드가 없으면 0이 아니라 null로 읽는다")
    void readsMissingPurchaseOrderFieldAsNull() {
        responseBody.set("""
                {"status": 200, "data": {"draftCount": 2, "overdueCount": 1}}
                """);

        PurchaseOrderOverviewResponse response = purchaseOrderOverviewClient.getOverview().getData();

        assertThat(response.confirmedCount()).isNull();
        assertThat(response.hasAllCounts()).isFalse();
    }

    @Test
    @DisplayName("SO-02를 조건 없이 부르고 지연은 요청 지연이 섞인 overdueCount가 아니라 승인 중 지연을 읽는다")
    void getsSalesOrderOverview() {
        responseBody.set("""
                {"status": 200, "data": {"activeCount": 12, "requestedCount": 7, "requestedUrgentCount": 2,
                 "approvedCount": 5, "approvedOverdueCount": 1, "overdueCount": 3, "receivedCount": 20,
                 "rejectedOrCanceledCount": 4}}
                """);

        SalesOrderOverviewResponse response = salesOrderOverviewClient.getOverview().getData();

        assertThat(requestUri.get().getPath()).isEqualTo("/api/v1/sales-orders/overview");
        assertThat(requestUri.get().getQuery()).isNull();
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response).isEqualTo(new SalesOrderOverviewResponse(7L, 5L, 1L));
    }
}
