package com.preber.erpsales.salesorder.infra.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.sun.net.httpserver.HttpServer;
import feign.FeignException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feign 클라이언트가 가정한 계약대로 경로와 본문을 보내고, 요청자의 Authorization을 넘기고, 응답을 읽는지 확인
 * Inventory 주소를 로컬 HTTP 서버로 바꿔 실제 OpenFeign 설정으로 호출
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
class SalesOrderStockClientTest {

    private static final Map<String, String> RECEIVED = new ConcurrentHashMap<>();
    private static final HttpServer INVENTORY = startInventory();
    private static final SalesOrderStockRequest REQUEST = new SalesOrderStockRequest(
            7L, "SO-2026-0001", 1L, 10L, "포장 파손",
            List.of(new SalesOrderStockRequest.Line(1, 100L, 3L), new SalesOrderStockRequest.Line(2, 101L, 5L)));

    @Autowired
    private SalesOrderStockClient client;

    // 출고와 입고 경로에 Inventory와 같은 모양의 응답을 준다. 발주 ID가 99면 재고 부족 409를 준다.
    private static HttpServer startInventory() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/internal/v1/stock-movements/", exchange -> {
                RECEIVED.put("method", exchange.getRequestMethod());
                RECEIVED.put("path", exchange.getRequestURI().getPath());
                RECEIVED.put("authorization", String.valueOf(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION)));
                RECEIVED.put("idempotencyKey", String.valueOf(exchange.getRequestHeaders().getFirst("Idempotency-Key")));
                RECEIVED.put("body", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                boolean insufficient = RECEIVED.get("body").contains("\"salesOrderId\":99");
                int status = insufficient ? 409 : 200;
                byte[] body = (insufficient ? """
                        {"status":409,"code":"STOCK_INSUFFICIENT","message":"재고가 부족합니다.",
                         "errors":[{"field":"lines[1].quantity","reason":"현재고 2, 요청 5"}]}
                        """ : """
                        {"status":200,"code":"OK","message":"요청이 성공했습니다.","data":{
                          "received":true,"salesOrderId":7,"orderNumber":"SO-2026-0001","warehouseId":1,
                          "appliedAt":"2026-12-16T03:00:00Z","movements":[
                            {"lineNumber":1,"itemId":100,"deltaQuantity":-3,"previousQuantity":20,"newQuantity":17},
                            {"lineNumber":2,"itemId":101,"deltaQuantity":-5,"previousQuantity":9,"newQuantity":4}]}}
                        """).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @DynamicPropertySource
    static void inventoryUrl(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.inventory.url", () -> "http://localhost:" + INVENTORY.getAddress().getPort());
    }

    @BeforeEach
    void setRequester() {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader(HttpHeaders.AUTHORIZATION, "Bearer hq-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        RECEIVED.clear();
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @AfterAll
    static void stopInventory() {
        INVENTORY.stop(0);
    }

    @Test
    @DisplayName("출고는 POST sales-order-shipments에 가정한 본문과 요청자 토큰을 보내고 결과를 읽는다 (Idempotency-Key 없음)")
    void shipsWithAssumedContract() {
        InventoryResponse<SalesOrderStockResponse> response = client.ship(REQUEST);

        assertThat(RECEIVED.get("method")).isEqualTo("POST");
        assertThat(RECEIVED.get("path")).isEqualTo("/internal/v1/stock-movements/sales-order-shipments");
        assertThat(RECEIVED.get("authorization")).isEqualTo("Bearer hq-token");
        assertThat(RECEIVED.get("idempotencyKey")).isEqualTo("null");
        JsonNode body = JsonMapper.builder().build().readTree(RECEIVED.get("body"));
        assertThat(body.get("salesOrderId").asLong()).isEqualTo(7L);
        assertThat(body.get("orderNumber").asString()).isEqualTo("SO-2026-0001");
        assertThat(body.get("warehouseId").asLong()).isEqualTo(1L);
        assertThat(body.get("actorUserId").asLong()).isEqualTo(10L);
        assertThat(body.get("memo").asString()).isEqualTo("포장 파손");
        assertThat(body.get("lines").get(1).get("lineNumber").asInt()).isEqualTo(2);
        assertThat(body.get("lines").get(1).get("itemId").asLong()).isEqualTo(101L);
        assertThat(body.get("lines").get(1).get("quantity").asLong()).isEqualTo(5L);

        assertThat(response.data().salesOrderId()).isEqualTo(7L);
        assertThat(response.data().appliedAt()).isEqualTo(Instant.parse("2026-12-16T03:00:00Z"));
        assertThat(response.data().movements()).containsExactly(
                new SalesOrderStockResponse.Movement(1, 100L, -3L, 20L, 17L),
                new SalesOrderStockResponse.Movement(2, 101L, -5L, 9L, 4L));
        assertThat(response.data().matches(REQUEST)).isTrue();
    }

    @Test
    @DisplayName("입고는 POST sales-order-receipts로 보낸다")
    void receivesWithAssumedPath() {
        client.receive(REQUEST);

        assertThat(RECEIVED.get("path")).isEqualTo("/internal/v1/stock-movements/sales-order-receipts");
        assertThat(RECEIVED.get("authorization")).isEqualTo("Bearer hq-token");
    }

    @Test
    @DisplayName("409 응답은 본문을 담은 FeignException으로 올라온다 (어댑터가 재고 부족을 읽을 수 있다)")
    void exposesConflictBody() {
        SalesOrderStockRequest insufficient = new SalesOrderStockRequest(
                99L, "SO-2026-0099", 1L, 10L, null, REQUEST.lines());

        assertThatThrownBy(() -> client.ship(insufficient))
                .isInstanceOfSatisfying(FeignException.class, exception -> {
                    assertThat(exception.status()).isEqualTo(409);
                    assertThat(exception.contentUTF8()).contains("STOCK_INSUFFICIENT");
                });
    }
}
