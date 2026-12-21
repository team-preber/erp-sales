package com.preber.erpsales.salesorder.infra.item;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
 * Feign 클라이언트가 Item INT-01 요청 본문을 보내고 응답(ErpResponse 형태)을 읽는지,
 * 요청자의 Authorization 헤더를 넘기는지 확인
 * Item 주소를 로컬 HTTP 서버로 바꿔 실제 OpenFeign 설정으로 호출
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
class ItemClientTest {

    private static final HttpServer ITEM = startItem();
    private static final AtomicReference<String> RECEIVED_METHOD = new AtomicReference<>();
    private static final AtomicReference<String> RECEIVED_PATH = new AtomicReference<>();
    private static final AtomicReference<String> RECEIVED_BODY = new AtomicReference<>();
    private static final AtomicReference<String> RECEIVED_AUTHORIZATION = new AtomicReference<>();

    @Autowired
    private ItemClient client;

    // POST /internal/v1/items/batch 에 Item과 같은 모양의 응답을 준다. 없는 ID(999)는 결과에서 빠진다.
    private static HttpServer startItem() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/internal/v1/items/batch", exchange -> {
                RECEIVED_METHOD.set(exchange.getRequestMethod());
                RECEIVED_PATH.set(exchange.getRequestURI().getPath());
                RECEIVED_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                RECEIVED_AUTHORIZATION.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                byte[] body = """
                        {"status":200,"code":"OK","message":"요청이 성공했습니다.","data":[
                          {"id":214,"sku":"EN-FLT-001","name":"오일필터","categoryPath":["엔진","필터"],
                           "barcode":"8801234567890","unit":"EA","safetyQuantity":10,"unitPrice":12000,"active":true},
                          {"id":215,"sku":"BR-PAD-002","name":"브레이크 패드","categoryPath":["제동"],
                           "barcode":null,"unit":"SET","safetyQuantity":5,"unitPrice":45000,"active":false}]}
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
    static void itemUrl(DynamicPropertyRegistry registry) {
        registry.add("erp.clients.item.url", () -> "http://localhost:" + ITEM.getAddress().getPort());
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @AfterAll
    static void stopItem() {
        ITEM.stop(0);
    }

    @Test
    @DisplayName("ID 목록을 itemIds 본문으로 보내고, 부품 응답의 필요한 필드를 읽고, Authorization 헤더를 넘긴다")
    void readsItemsAndForwardsAuthorization() {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader(HttpHeaders.AUTHORIZATION, "Bearer branch-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        ItemServiceResponse<List<ItemInfo>> response = client.getItems(new ItemBatchRequest(List.of(214L, 215L, 999L)));

        assertThat(response.data()).containsExactly(
                new ItemInfo(214L, "EN-FLT-001", "오일필터", "EA", 12000L, true),
                new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, false));
        assertThat(RECEIVED_METHOD.get()).isEqualTo("POST");
        assertThat(RECEIVED_PATH.get()).isEqualTo("/internal/v1/items/batch");
        assertThat(RECEIVED_BODY.get()).isEqualTo("{\"itemIds\":[214,215,999]}");
        assertThat(RECEIVED_AUTHORIZATION.get()).isEqualTo("Bearer branch-token");
    }
}
