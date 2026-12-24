package com.preber.erpinventory.warehouse.infra.client.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import com.sun.net.httpserver.HttpServer;
import feign.FeignException;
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
 * Procurement 내부 API 호출을 로컬 HTTP 서버로 검증한다.
 * 요청 경로, 쿼리, 토큰 전달과 응답 본문 변환, 실패 응답의 예외 변환을 실제 OpenFeign 설정으로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnablePostgresTestContainer
@EnableRedisTestContainer
class ProcurementClientTest {

    private static HttpServer server;
    private static final AtomicReference<URI> requestUri = new AtomicReference<>();
    private static final AtomicReference<String> authorization = new AtomicReference<>();
    private static final AtomicReference<Integer> responseStatus = new AtomicReference<>();
    private static final AtomicReference<String> responseBody = new AtomicReference<>();

    @Autowired
    private ProcurementClient procurementClient;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requestUri.set(exchange.getRequestURI());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), body.length);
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
    static void procurementUrl(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.procurement.url", () -> "http://localhost:" + server.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        requestUri.set(null);
        authorization.set(null);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static void respond(int status, String body) {
        responseStatus.set(status);
        responseBody.set(body);
    }

    private static void authenticateWithToken(String tokenValue) {
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .subject("1")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    @DisplayName("창고 ID를 쿼리로 보내고 요청 사용자의 토큰을 전달하며 응답의 data를 읽는다")
    void requestsInProgressWithRelayedToken() {
        respond(200, """
                {"status": 200, "data": {"warehouseId": 1, "inProgress": true}}
                """);
        authenticateWithToken("user-access-token");

        ErpResponse<PurchaseOrderInProgressResponse> response = procurementClient.getInProgress(1L);

        assertThat(requestUri.get().getPath()).isEqualTo("/internal/v1/purchase-orders/in-progress");
        assertThat(requestUri.get().getQuery()).isEqualTo("warehouseId=1");
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response.getData()).isEqualTo(new PurchaseOrderInProgressResponse(1L, true));
    }

    @Test
    @DisplayName("인증 정보가 없으면 Authorization 헤더를 보내지 않는다")
    void omitsAuthorizationWithoutAuthentication() {
        respond(200, """
                {"status": 200, "data": {"warehouseId": 1, "inProgress": false}}
                """);

        procurementClient.getInProgress(1L);

        assertThat(authorization.get()).isNull();
    }

    @Test
    @DisplayName("오류 응답은 FeignException으로 바뀐다")
    void throwsFeignExceptionOnErrorResponse() {
        respond(500, """
                {"status": 500, "code": "INTERNAL_SERVER_ERROR", "message": "서버 오류가 발생했습니다."}
                """);

        Throwable thrown = catchThrowable(() -> procurementClient.getInProgress(1L));

        assertThat(thrown).isInstanceOfSatisfying(FeignException.class,
                exception -> assertThat(exception.status()).isEqualTo(500));
    }
}
