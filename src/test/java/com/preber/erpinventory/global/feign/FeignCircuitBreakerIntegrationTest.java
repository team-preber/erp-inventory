package com.preber.erpinventory.global.feign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Feign 호출이 실제 서킷 브레이커 설정을 거치는지 로컬 HTTP 서버로 검증한다.
 * 빨리 차단되도록 판단에 쓰는 호출 수만 4건으로 줄이고 나머지 기준은 application.yaml 값을 쓴다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "resilience4j.circuitbreaker.configs.default.sliding-window-size=4",
        "resilience4j.circuitbreaker.configs.default.minimum-number-of-calls=4"})
@EnablePostgresTestContainer
@EnableRedisTestContainer
@ExtendWith(OutputCaptureExtension.class)
class FeignCircuitBreakerIntegrationTest {

    private static final String ITEMS_PATH = "/internal/v1/items/batch";
    private static final String CATEGORIES_PATH = "/internal/v1/categories";
    private static final String USER_PATH = "/internal/v1/users/3";
    private static final String EMPTY_LIST = "{\"status\": 200, \"data\": []}";

    private static HttpServer server;
    private static final Map<String, Integer> statuses = new ConcurrentHashMap<>();
    private static final Map<String, AtomicInteger> callCounts = new ConcurrentHashMap<>();

    @Autowired
    private StockItemReader stockItemReader;

    @Autowired
    private StockActorReader stockActorReader;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            callCounts.computeIfAbsent(path, key -> new AtomicInteger()).incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] body = EMPTY_LIST.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statuses.getOrDefault(path, 200), body.length);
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
        registry.add("erp.clients.user.url", () -> url);
    }

    @BeforeEach
    void setUp() {
        statuses.clear();
        callCounts.clear();
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    @Test
    @DisplayName("5xx가 반복되면 차단하고, 차단 중에는 호출하지 않고 같은 503 오류로 응답한다")
    void opensOnServerErrors() {
        blockItemClient();

        statuses.put(ITEMS_PATH, 200);
        assertItemUnavailable();

        assertThat(callCount(ITEMS_PATH)).isEqualTo(4);
        assertThat(stateOf("erp-item")).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    @DisplayName("차단 중에는 스택 트레이스 없이 한 줄만 로그로 남긴다")
    void logsOneLineWhileOpen(CapturedOutput output) {
        blockItemClient();
        int before = output.getOut().length();

        assertItemUnavailable();

        String logged = output.getOut().substring(before);
        assertThat(logged).contains("부품 일괄 조회가 차단됐습니다").doesNotContain("\tat ");
    }

    @Test
    @DisplayName("4xx는 반복돼도 차단하지 않는다")
    void ignoresClientErrors() {
        statuses.put(USER_PATH, 404);

        for (int call = 0; call < 10; call++) {
            assertErrorCode(catchThrowable(() -> stockActorReader.readActor(3L)),
                    StockErrorCode.USER_SERVICE_UNAVAILABLE);
        }

        assertThat(callCount(USER_PATH)).isEqualTo(10);
        assertThat(stateOf("erp-user")).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("부품 조회가 차단돼도 같은 Item을 부르는 분류 조회는 호출한다")
    void separatesCircuitsByClient() {
        blockItemClient();

        assertThat(stockItemReader.readCategoriesWithChildren(List.of(1L))).isEmpty();

        assertThat(callCount(CATEGORIES_PATH)).isEqualTo(1);
        assertThat(stateOf("erp-item")).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    @DisplayName("시험 호출 3건이 성공하면 다시 정상으로 돌아온다")
    void closesAfterSuccessfulTrials() {
        blockItemClient();
        statuses.put(ITEMS_PATH, 200);
        circuitBreakerRegistry.circuitBreaker("erp-item").transitionToHalfOpenState();

        for (int call = 0; call < 3; call++) {
            assertThat(stockItemReader.readItems(List.of(1L))).isEmpty();
        }

        assertThat(stateOf("erp-item")).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("application.yaml의 실패율, 차단 시간, 시험 호출 수가 회로에 적용된다")
    void appliesConfiguredThresholds() {
        stockItemReader.readItems(List.of(1L));

        CircuitBreaker circuitBreaker = circuitBreakerRegistry.find("erp-item").orElseThrow();

        assertThat(circuitBreaker.getCircuitBreakerConfig().getFailureRateThreshold()).isEqualTo(50);
        assertThat(circuitBreaker.getCircuitBreakerConfig().getWaitIntervalFunctionInOpenState().apply(1))
                .isEqualTo(Duration.ofSeconds(10).toMillis());
        assertThat(circuitBreaker.getCircuitBreakerConfig().getPermittedNumberOfCallsInHalfOpenState()).isEqualTo(3);
    }

    private void blockItemClient() {
        statuses.put(ITEMS_PATH, 503);
        for (int call = 0; call < 4; call++) {
            assertItemUnavailable();
        }
    }

    private void assertItemUnavailable() {
        assertErrorCode(catchThrowable(() -> stockItemReader.readItems(List.of(1L))),
                StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }

    private static void assertErrorCode(Throwable thrown, StockErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    private CircuitBreaker.State stateOf(String name) {
        return circuitBreakerRegistry.circuitBreaker(name).getState();
    }

    private static int callCount(String path) {
        return callCounts.getOrDefault(path, new AtomicInteger()).get();
    }
}
