package com.preber.erpsales.global.feign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.salesorder.exception.InsufficientStockException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouseReader;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockRequest;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockWriter;
import com.preber.erpsales.salesorder.infra.item.ItemReader;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.State;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Feign 서킷 브레이커를 실제 OpenFeign 설정과 로컬 HTTP 서버로 확인한다.
 * 기준은 테스트용으로 낮춘다: 최근 4건 중 절반 이상 실패하면 차단, 부품 조회는 200ms 안에 응답이 없으면 실패
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest(properties = {
        "resilience4j.circuitbreaker.configs.default.sliding-window-size=4",
        "resilience4j.circuitbreaker.configs.default.minimum-number-of-calls=4",
        "resilience4j.circuitbreaker.configs.default.permitted-number-of-calls-in-half-open-state=2",
        "spring.cloud.openfeign.client.config.item.read-timeout=200"
})
class FeignCircuitBreakerIntegrationTest {

    private static final int CALLS_TO_OPEN = 4;
    private static final String WAREHOUSE_CIRCUIT = "inventory-warehouse";
    private static final String STOCK_CIRCUIT = "inventory-sales-order-stock";
    private static final String ITEM_CIRCUIT = "item";
    private static final SalesOrderStockRequest STOCK_REQUEST = new SalesOrderStockRequest(
            7L, "SO-2026-0001", 1L, 10L, null, List.of(new SalesOrderStockRequest.Line(1, 100L, 3L)));

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static volatile int status;
    private static volatile String body;
    private static volatile long delayMillis;
    private static final HttpServer SERVER = startServer();

    @Autowired
    private InventoryWarehouseReader warehouseReader;

    @Autowired
    private SalesOrderStockWriter stockWriter;

    @Autowired
    private ItemReader itemReader;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private MeterRegistry meterRegistry;

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(EXECUTOR);
            server.createContext("/", exchange -> {
                REQUESTS.incrementAndGet();
                byte[] response = body.getBytes(StandardCharsets.UTF_8);
                int responseStatus = status;
                sleep(delayMillis);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(responseStatus, response.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(response);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.inventory.url", () -> "http://localhost:" + SERVER.getAddress().getPort());
        registry.add("erp.clients.item.url", () -> "http://localhost:" + SERVER.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
        REQUESTS.set(0);
        respond(200, "{}");
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
        EXECUTOR.shutdownNow();
    }

    private static void respond(int newStatus, String newBody) {
        status = newStatus;
        body = newBody;
        delayMillis = 0;
    }

    private static void respondWarehouse() {
        respond(200, """
                {"status":200,"code":"OK","data":{"id":102,"name":"강남 지점","type":"BRANCH",
                 "supplyWarehouseId":1,"supplyWarehouseName":"서울 창고","active":true}}
                """);
    }

    private static void repeat(int times, ThrowingCallable call) {
        for (int i = 0; i < times; i++) {
            catchThrowable(call);
        }
    }

    private State stateOf(String circuit) {
        return circuitBreakerRegistry.circuitBreaker(circuit).getState();
    }

    private static void assertErrorCode(ThrowingCallable call, SalesErrorCode errorCode) {
        assertThatThrownBy(call).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Test
    @DisplayName("5xx가 반복되면 창고 조회를 차단하고, 차단 중에는 호출하지 않고 같은 503 오류로 응답한다")
    void opensOnServerErrors() {
        respond(500, "{}");

        for (int i = 0; i < CALLS_TO_OPEN; i++) {
            assertErrorCode(() -> warehouseReader.read(102L), SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
        assertThat(stateOf(WAREHOUSE_CIRCUIT)).isEqualTo(State.OPEN);

        assertErrorCode(() -> warehouseReader.read(102L), SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        assertThat(REQUESTS).hasValue(CALLS_TO_OPEN);
    }

    @Test
    @DisplayName("응답이 늦어 타임아웃이 반복되면 부품 조회를 차단한다")
    void opensOnTimeouts() {
        delayMillis = 400;

        repeat(CALLS_TO_OPEN, () -> itemReader.readAll(List.of(100L)));
        assertThat(stateOf(ITEM_CIRCUIT)).isEqualTo(State.OPEN);

        assertErrorCode(() -> itemReader.readAll(List.of(100L)), SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
        assertThat(REQUESTS).hasValue(CALLS_TO_OPEN);
    }

    @Test
    @DisplayName("재고 반영도 차단 중에는 호출하지 않고 503 오류로 응답한다")
    void opensStockCircuit() {
        respond(503, "{}");

        repeat(CALLS_TO_OPEN, () -> stockWriter.ship(STOCK_REQUEST));
        assertThat(stateOf(STOCK_CIRCUIT)).isEqualTo(State.OPEN);

        // 출고와 입고는 같은 클라이언트라 함께 차단된다.
        assertErrorCode(() -> stockWriter.receive(STOCK_REQUEST), SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
        assertThat(REQUESTS).hasValue(CALLS_TO_OPEN);
    }

    @Test
    @DisplayName("없는 창고(404)가 반복되어도 차단하지 않고 빈 결과를 돌려준다")
    void ignoresNotFound() {
        respond(404, "{}");

        for (int i = 0; i < CALLS_TO_OPEN * 2; i++) {
            assertThat(warehouseReader.read(999L)).isEmpty();
        }
        assertThat(stateOf(WAREHOUSE_CIRCUIT)).isEqualTo(State.CLOSED);
    }

    @Test
    @DisplayName("재고 부족(409)이 반복되어도 차단하지 않고 부족한 라인을 그대로 담는다")
    void ignoresInsufficientStock() {
        respond(409, """
                {"status":409,"code":"STOCK_INSUFFICIENT","message":"재고가 부족합니다.",
                 "errors":[{"field":"lines[0].quantity","reason":"현재고 2, 요청 3"}]}
                """);

        for (int i = 0; i < CALLS_TO_OPEN * 2; i++) {
            assertThatThrownBy(() -> stockWriter.ship(STOCK_REQUEST))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            exception -> assertThat(exception.getErrors()).hasSize(1));
        }
        assertThat(stateOf(STOCK_CIRCUIT)).isEqualTo(State.CLOSED);
    }

    @Test
    @DisplayName("한 클라이언트가 차단되어도 같은 Inventory를 부르는 다른 클라이언트와 부품 조회는 호출한다")
    void separatesCircuitsByClient() {
        respond(500, "{}");
        repeat(CALLS_TO_OPEN, () -> stockWriter.ship(STOCK_REQUEST));
        assertThat(stateOf(STOCK_CIRCUIT)).isEqualTo(State.OPEN);

        respondWarehouse();
        assertThat(warehouseReader.read(102L)).isPresent();
        respond(200, "{\"status\":200,\"code\":\"OK\",\"data\":[]}");
        assertThat(itemReader.readAll(List.of(100L))).isEmpty();
    }

    @Test
    @DisplayName("시험 호출이 성공하면 다시 정상으로 돌아온다")
    void closesAfterSuccessfulTrial() {
        respond(500, "{}");
        repeat(CALLS_TO_OPEN, () -> warehouseReader.read(102L));
        // 차단 시간(10초)을 기다리지 않고 시험 호출 상태로 바꾼다.
        circuitBreakerRegistry.circuitBreaker(WAREHOUSE_CIRCUIT).transitionToHalfOpenState();

        respondWarehouse();
        assertThat(warehouseReader.read(102L)).isPresent();
        assertThat(warehouseReader.read(102L)).isPresent();

        assertThat(stateOf(WAREHOUSE_CIRCUIT)).isEqualTo(State.CLOSED);
    }

    @Test
    @DisplayName("회로 상태를 지표로 남긴다")
    void exposesStateMetric() {
        respondWarehouse();
        warehouseReader.read(102L);

        assertThat(meterRegistry.find("resilience4j.circuitbreaker.state")
                .tag("name", WAREHOUSE_CIRCUIT).tag("state", "closed").gauge())
                .isNotNull()
                .satisfies(gauge -> assertThat(gauge.value()).isEqualTo(1.0));
    }

    @Test
    @DisplayName("application.yml의 실패율과 차단 시간이 클라이언트 회로에 적용된다")
    void appliesConfiguredThresholds() {
        respondWarehouse();
        warehouseReader.read(102L);

        CircuitBreakerConfig config = circuitBreakerRegistry.circuitBreaker(WAREHOUSE_CIRCUIT).getCircuitBreakerConfig();
        assertThat(config.getFailureRateThreshold()).isEqualTo(50f);
        assertThat(config.getWaitIntervalFunctionInOpenState().apply(1)).isEqualTo(10_000L);
    }
}
