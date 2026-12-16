package com.preber.erpsales.salesorder.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.salesorder.infra.inventory.InventoryResponse;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouse;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouseClient;
import com.preber.erpsales.salesorder.infra.item.ItemClient;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import com.preber.erpsales.salesorder.infra.item.ItemServiceResponse;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 발주 요청 등록(SO-04)을 실제 DB(Testcontainers PostgreSQL), 실제 보안 필터, 실제 서명 토큰으로 확인하는 통합 테스트
 * Inventory와 Item은 Feign 클라이언트만 mock으로 바꾸고, Reader의 예외 변환부터는 실제 코드를 쓴다.
 * 단위 테스트로는 볼 수 없는 것: 트랜잭션 커밋과 롤백, cascade 저장, 채번 행 증가와 롤백, 응답과 DB의 일치
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
@AutoConfigureMockMvc
class SalesOrderApiIntegrationTest {

    private static final String BASE_PATH = "/api/v1/sales-orders";
    // 서울 2026-12-14 10:00
    private static final Instant NOW = Instant.parse("2026-12-14T01:00:00Z");
    private static final Long GANGNAM = 102L;
    private static final Long SEOUL_HQ = 1L;
    private static final InventoryWarehouse GANGNAM_BRANCH =
            new InventoryWarehouse(GANGNAM, "강남 지점", "BRANCH", SEOUL_HQ, "서울 창고", true);
    private static final InventoryWarehouse SEOUL_WAREHOUSE =
            new InventoryWarehouse(SEOUL_HQ, "서울 창고", "HQ", null, null, true);
    private static final ItemInfo OIL_FILTER = new ItemInfo(214L, "EN-FLT-001", "오일필터", "EA", 12000L, true);
    private static final ItemInfo BRAKE_PAD = new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, true);
    private static final String VALID_BODY = """
            {"desiredArrivalDate":"2026-12-20","requestMemo":"주말 전 도착 부탁드립니다",
             "lines":[{"itemId":214,"quantity":3},{"itemId":215,"quantity":2,"urgency":"URGENT"}]}
            """;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private InventoryWarehouseClient inventoryWarehouseClient;

    @MockitoBean
    private ItemClient itemClient;

    @TestBean
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    @BeforeEach
    void setUp() {
        givenWarehouse(GANGNAM_BRANCH);
        givenWarehouse(SEOUL_WAREHOUSE);
        givenItems(List.of(OIL_FILTER, BRAKE_PAD));
    }

    // MockMvc 요청은 각자 커밋되므로 테스트 트랜잭션 롤백 대신 직접 지운다. 자식 테이블부터 지운다.
    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM sales_order_histories");
        jdbcTemplate.update("DELETE FROM sales_order_lines");
        jdbcTemplate.update("DELETE FROM sales_orders");
        jdbcTemplate.update("DELETE FROM sales_order_number_sequences");
    }

    private void givenWarehouse(InventoryWarehouse warehouse) {
        given(inventoryWarehouseClient.getWarehouse(warehouse.id()))
                .willReturn(new InventoryResponse<>(200, "OK", warehouse));
    }

    private void givenItems(List<ItemInfo> items) {
        given(itemClient.getItems(any())).willReturn(new ItemServiceResponse<>(200, "OK", items));
    }

    private static String branchStaff() {
        return SalesTestTokens.bearer(20L, "이지점", "BRANCH_STAFF", GANGNAM);
    }

    private MvcTestResult create(String authorization, String body) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(BASE_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request.exchange();
    }

    private static void assertErrorCode(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private int count(String table) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private void assertNothingSaved() {
        assertThat(count("sales_orders")).isZero();
        assertThat(count("sales_order_lines")).isZero();
        assertThat(count("sales_order_histories")).isZero();
        assertThat(count("sales_order_number_sequences")).isZero();
    }

    @Test
    @DisplayName("등록하면 201과 요약을 돌려주고, 주문, 라인 스냅샷, REQUEST 이력, 채번 행이 함께 저장된다")
    void createsOrder() {
        MvcTestResult result = create(branchStaff(), VALID_BODY);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("REQUESTED");
        assertThat(result).bodyJson().extractingPath("$.data.urgency").isEqualTo("URGENT");
        assertThat(result).bodyJson().extractingPath("$.data.requestedAt").isEqualTo("2026-12-14T10:00:00+09:00");
        assertThat(result).bodyJson().extractingPath("$.data.lineCount").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data.totalQuantity").isEqualTo(5);
        assertThat(result).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of("CANCEL"));

        Map<String, Object> order = jdbcTemplate.queryForMap("SELECT * FROM sales_orders");
        assertThat(order)
                .containsEntry("order_number", "SO-2026-0001")
                .containsEntry("status", "REQUESTED")
                .containsEntry("urgency", "URGENT")
                .containsEntry("branch_warehouse_id", GANGNAM)
                .containsEntry("branch_warehouse_name", "강남 지점")
                .containsEntry("shipping_warehouse_id", SEOUL_HQ)
                .containsEntry("shipping_warehouse_name", "서울 창고")
                .containsEntry("requested_by_user_id", 20L)
                .containsEntry("requested_by_name", "이지점")
                .containsEntry("version", 0L);

        List<Map<String, Object>> lines = jdbcTemplate.queryForList(
                "SELECT line_number, item_id, item_sku, item_name, unit, unit_price, urgency, quantity "
                        + "FROM sales_order_lines ORDER BY line_number");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0))
                .containsEntry("line_number", 1)
                .containsEntry("item_id", 214L)
                .containsEntry("item_sku", "EN-FLT-001")
                .containsEntry("item_name", "오일필터")
                .containsEntry("unit", "EA")
                .containsEntry("urgency", "NORMAL")
                .containsEntry("quantity", 3L);
        assertThat(lines.get(0).get("unit_price").toString()).isEqualTo("12000.00");
        assertThat(lines.get(1))
                .containsEntry("line_number", 2)
                .containsEntry("item_sku", "BR-PAD-002")
                .containsEntry("unit", "SET")
                .containsEntry("urgency", "URGENT")
                .containsEntry("quantity", 2L);

        Map<String, Object> history = jdbcTemplate.queryForMap("SELECT * FROM sales_order_histories");
        assertThat(history)
                .containsEntry("action", "REQUEST")
                .containsEntry("new_status", "REQUESTED")
                .containsEntry("actor_user_id", 20L)
                .containsEntry("actor_name", "이지점")
                .containsEntry("actor_role", "BRANCH_STAFF");
        assertThat(history.get("previous_status")).isNull();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT last_seq FROM sales_order_number_sequences WHERE year = 2026", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("연속으로 등록하면 번호가 0001, 0002로 이어진다")
    void numbersSequentially() {
        MvcTestResult first = create(branchStaff(), VALID_BODY);
        MvcTestResult second = create(SalesTestTokens.bearer(21L, "박지점", "BRANCH_MANAGER", GANGNAM), VALID_BODY);

        assertThat(first).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
        assertThat(second).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0002");
        assertThat(count("sales_orders")).isEqualTo(2);
    }

    @Test
    @DisplayName("비활성, 미등록 부품이 있으면 400 ITEM_UNAVAILABLE과 errors를 돌려주고 아무것도 저장하지 않는다")
    void rejectsUnavailableItems() {
        givenItems(List.of(OIL_FILTER, new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, false)));

        MvcTestResult result = create(branchStaff(), """
                {"desiredArrivalDate":"2026-12-20",
                 "lines":[{"itemId":214,"quantity":1},{"itemId":215,"quantity":1},{"itemId":999,"quantity":1}]}
                """);

        assertErrorCode(result, HttpStatus.BAD_REQUEST, "ITEM_UNAVAILABLE");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("lines[1].itemId");
        assertThat(result).bodyJson().extractingPath("$.errors[1].field").isEqualTo("lines[2].itemId");
        assertNothingSaved();
    }

    @Test
    @DisplayName("지점 창고에 담당 공급 창고가 없으면 409 SHIP_WAREHOUSE_NOT_MAPPED이고 부품 조회와 저장을 하지 않는다")
    void rejectsBranchWithoutSupply() {
        givenWarehouse(new InventoryWarehouse(GANGNAM, "강남 지점", "BRANCH", null, null, true));

        assertErrorCode(create(branchStaff(), VALID_BODY), HttpStatus.CONFLICT, "SHIP_WAREHOUSE_NOT_MAPPED");
        then(itemClient).shouldHaveNoInteractions();
        assertNothingSaved();
    }

    @Test
    @DisplayName("Inventory 장애면 503 INVENTORY_SERVICE_UNAVAILABLE이고 저장하지 않는다")
    void respondsUnavailableWhenInventoryFails() {
        Request request = Request.create(
                HttpMethod.GET, "/api/v1/warehouses/102", Map.of(), null, StandardCharsets.UTF_8, null);
        Response response = Response.builder().status(500).reason("error").request(request).headers(Map.of()).build();
        given(inventoryWarehouseClient.getWarehouse(GANGNAM))
                .willThrow(FeignException.errorStatus("InventoryWarehouseClient#getWarehouse", response));

        assertErrorCode(create(branchStaff(), VALID_BODY),
                HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE");
        assertNothingSaved();
    }

    @Test
    @DisplayName("본사 역할은 403, 토큰이 없으면 401이고 저장하지 않는다")
    void rejectsUnauthorizedUsers() {
        assertErrorCode(create(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), VALID_BODY),
                HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        assertErrorCode(create(null, VALID_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        then(inventoryWarehouseClient).shouldHaveNoInteractions();
        assertNothingSaved();
    }

    @Test
    @DisplayName("도착 희망일이 오늘(서울 날짜)이면 400 INVALID_ARRIVAL_DATE이고 외부 조회와 저장을 하지 않는다")
    void rejectsTodayArrival() {
        MvcTestResult result = create(branchStaff(), """
                {"desiredArrivalDate":"2026-12-14","lines":[{"itemId":214,"quantity":1}]}
                """);

        assertErrorCode(result, HttpStatus.BAD_REQUEST, "INVALID_ARRIVAL_DATE");
        then(inventoryWarehouseClient).shouldHaveNoInteractions();
        assertNothingSaved();
    }

    @Test
    @DisplayName("채번 뒤 저장이 실패하면 채번 행 증가도 함께 롤백된다")
    void rollsBackNumberWhenSaveFails() {
        // SKU 컬럼(30자)보다 긴 값이 오면 라인 INSERT가 실패한다. 채번은 이미 끝난 뒤다.
        givenItems(List.of(new ItemInfo(214L, "S".repeat(31), "오일필터", "EA", 12000L, true), BRAKE_PAD));

        MvcTestResult failed = create(branchStaff(), VALID_BODY);

        assertThat(failed).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertNothingSaved();

        givenItems(List.of(OIL_FILTER, BRAKE_PAD));
        assertThat(create(branchStaff(), VALID_BODY)).bodyJson()
                .extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
    }
}
