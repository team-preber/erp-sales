package com.preber.erpsales.salesorder.infra.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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

/**
 * Feign 클라이언트가 Inventory 응답(ErpResponse 형태)을 읽고, 요청자의 Authorization 헤더를 넘기는지 확인
 * Inventory 주소를 로컬 HTTP 서버로 바꿔 실제 OpenFeign 설정으로 호출
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
class InventoryWarehouseClientTest {

    private static final HttpServer INVENTORY = startInventory();
    private static final AtomicReference<String> RECEIVED_PATH = new AtomicReference<>();
    private static final AtomicReference<String> RECEIVED_AUTHORIZATION = new AtomicReference<>();

    @Autowired
    private InventoryWarehouseClient client;

    // GET /api/v1/warehouses/{id} 에 Inventory와 같은 모양의 응답을 준다.
    private static HttpServer startInventory() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/api/v1/warehouses/", exchange -> {
                RECEIVED_PATH.set(exchange.getRequestURI().getPath());
                RECEIVED_AUTHORIZATION.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                byte[] body = """
                        {"status":200,"code":"OK","message":"요청이 성공했습니다.","data":{
                          "id":102,"code":"WH-BR-001","name":"강남 지점","type":"BRANCH",
                          "supplyWarehouseId":1,"supplyWarehouseCode":"WH-HQ-001","supplyWarehouseName":"서울 창고",
                          "address":"서울특별시 강남구","active":true}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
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

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @AfterAll
    static void stopInventory() {
        INVENTORY.stop(0);
    }

    @Test
    @DisplayName("창고 응답의 필요한 필드를 읽고, 요청자의 Authorization 헤더를 그대로 넘긴다")
    void readsWarehouseAndForwardsAuthorization() {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader(HttpHeaders.AUTHORIZATION, "Bearer branch-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        InventoryResponse<InventoryWarehouse> response = client.getWarehouse(102L);

        assertThat(response.data()).isEqualTo(
                new InventoryWarehouse(102L, "강남 지점", "BRANCH", 1L, "서울 창고", true));
        assertThat(RECEIVED_PATH.get()).isEqualTo("/api/v1/warehouses/102");
        assertThat(RECEIVED_AUTHORIZATION.get()).isEqualTo("Bearer branch-token");
    }
}
