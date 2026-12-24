package com.preber.erpinventory.stock.infra.client.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.CategoryResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.sun.net.httpserver.HttpServer;
import feign.FeignException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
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
 * Item 내부 API 호출을 로컬 HTTP 서버로 검증한다.
 * 요청 경로, 본문, 토큰 전달과 응답 본문 변환, 실패 응답의 예외 변환을 실제 OpenFeign 설정으로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnablePostgresTestContainer
@EnableRedisTestContainer
class ItemClientTest {

    private static HttpServer server;
    private static final AtomicReference<String> requestMethod = new AtomicReference<>();
    private static final AtomicReference<URI> requestUri = new AtomicReference<>();
    private static final AtomicReference<String> requestBody = new AtomicReference<>();
    private static final AtomicReference<String> authorization = new AtomicReference<>();
    private static final AtomicReference<Integer> responseStatus = new AtomicReference<>();
    private static final AtomicReference<String> responseBody = new AtomicReference<>();

    @Autowired
    private ItemClient itemClient;

    @Autowired
    private ItemCategoryClient itemCategoryClient;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requestMethod.set(exchange.getRequestMethod());
            requestUri.set(exchange.getRequestURI());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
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
    static void itemUrl(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.item.url", () -> "http://localhost:" + server.getAddress().getPort());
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
    @DisplayName("부품 ID 목록을 itemIds 본문으로 POST하고 요청 사용자의 토큰을 전달하며 응답 data의 부품 배열을 읽는다")
    void requestsBatchWithRelayedToken() {
        respond(200, """
                {"status": 200, "data": [
                  {"id": 214, "sku": "ENG-OIL", "name": "엔진오일", "categoryPath": ["엔진", "오일"],
                   "barcode": "8801234567890", "unit": "EA", "safetyQuantity": 50, "unitPrice": 8400, "active": true}]}
                """);
        authenticateWithToken("user-access-token");

        ErpResponse<List<ItemResponse>> response = itemClient.getItems(new ItemBatchRequest(List.of(214L, 999L)));

        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestUri.get().getPath()).isEqualTo("/internal/v1/items/batch");
        assertThat(requestBody.get()).isEqualToIgnoringWhitespace("{\"itemIds\":[214,999]}");
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response.getData()).containsExactly(
                new ItemResponse(214L, "ENG-OIL", "엔진오일", List.of("엔진", "오일"), "8801234567890", "EA", 50, 8400L, true));
    }

    @Test
    @DisplayName("분류 ID 목록을 반복 쿼리로, 하위 분류 포함 여부를 함께 내부 GET에 전달하고 상위 분류 ID를 읽는다")
    void readsCategoriesWithRelayedToken() {
        respond(200, """
                {"status":200,"data":[
                  {"id":1,"code":"ENG","name":"엔진","parentCategoryId":null},
                  {"id":12,"code":"ENG-FLT","name":"필터","parentCategoryId":1}]}
                """);
        authenticateWithToken("user-access-token");

        ErpResponse<List<CategoryResponse>> response = itemCategoryClient.getCategories(List.of(1L, 12L), true);

        assertThat(requestMethod.get()).isEqualTo("GET");
        assertThat(requestUri.get().getPath()).isEqualTo("/internal/v1/categories");
        assertThat(requestUri.get().getQuery().split("&"))
                .containsExactlyInAnyOrder("categoryIds=1", "categoryIds=12", "includeChildren=true");
        assertThat(authorization.get()).isEqualTo("Bearer user-access-token");
        assertThat(response.getData()).containsExactly(new CategoryResponse(1L, null), new CategoryResponse(12L, 1L));
    }

    @Test
    @DisplayName("오류 응답은 FeignException으로 바뀐다")
    void throwsFeignExceptionOnErrorResponse() {
        respond(503, """
                {"status": 503, "code": "SERVICE_UNAVAILABLE", "message": "잠시 후 다시 시도해 주세요."}
                """);

        Throwable thrown = catchThrowable(() -> itemClient.getItems(new ItemBatchRequest(List.of(1L))));

        assertThat(thrown).isInstanceOfSatisfying(FeignException.class,
                exception -> assertThat(exception.status()).isEqualTo(503));
    }
}
