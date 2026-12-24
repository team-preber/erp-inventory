package com.preber.erpinventory.stock.infra.client.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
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
 * User 내부 API 호출을 로컬 HTTP 서버로 검증한다.
 * 요청 경로, 토큰 전달과 응답 본문 변환, 실패 응답의 예외 변환을 실제 OpenFeign 설정으로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnablePostgresTestContainer
@EnableRedisTestContainer
class UserClientTest {

    private static HttpServer server;
    private static final AtomicReference<String> requestMethod = new AtomicReference<>();
    private static final AtomicReference<URI> requestUri = new AtomicReference<>();
    private static final AtomicReference<String> authorization = new AtomicReference<>();
    private static final AtomicReference<Integer> responseStatus = new AtomicReference<>();
    private static final AtomicReference<String> responseBody = new AtomicReference<>();

    @Autowired
    private UserClient userClient;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requestMethod.set(exchange.getRequestMethod());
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
    static void userUrl(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.user.url", () -> "http://localhost:" + server.getAddress().getPort());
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
    @DisplayName("사용자 ID 경로로 GET하고 요청 사용자의 토큰을 전달하며 응답 data의 ID, 이름, 사번을 읽는다")
    void requestsUserWithRelayedToken() {
        respond(200, """
                {"status": 200, "code": "OK", "data": {"id": 3, "name": "정민수", "employeeNumber": "BR002"}}
                """);
        authenticateWithToken("user-access-token");

        ErpResponse<UserResponse> response = userClient.getUser(3L);

        assertThat(requestMethod.get()).isEqualTo("GET");
        assertThat(requestUri.get().getPath()).isEqualTo("/internal/v1/users/3");
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response.getData()).isEqualTo(new UserResponse(3L, "정민수", "BR002"));
    }

    @Test
    @DisplayName("오류 응답은 본문을 담은 FeignException으로 바뀐다")
    void throwsFeignExceptionOnErrorResponse() {
        respond(404, """
                {"status": 404, "code": "USER_NOT_FOUND", "message": "사용자를 찾을 수 없습니다."}
                """);

        Throwable thrown = catchThrowable(() -> userClient.getUser(99L));

        assertThat(thrown).isInstanceOfSatisfying(FeignException.class, exception -> {
            assertThat(exception.status()).isEqualTo(404);
            assertThat(exception.contentUTF8()).contains("USER_NOT_FOUND");
        });
    }
}
