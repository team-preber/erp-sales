package com.preber.erpsales.salesorder.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.kafka.producer.ErpKafkaPublisher;
import com.preber.erpcommon.saga.SagaDeadlineMonitor;
import com.preber.erpcommon.testsupport.container.EnableKafkaTestContainer;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.messaging.SalesOrderStockMessages;
import com.preber.erpsales.salesorder.infra.messaging.StockCommandPayload;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 메시지 방식의 승인(SO-05)과 도착 확인(SO-08)을 실제 DB와 실제 Kafka(Testcontainers)로 확인하는 통합 테스트
 * Inventory는 명령 토픽을 읽어 모아 두는 FakeInventory가 대신하고, 답장은 테스트가 직접 보낸다.
 * 기한 확인은 주기 작업을 끄고 SagaDeadlineMonitor를 직접 부른다.
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@EnableKafkaTestContainer
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "erp.sales.stock-saga.enabled=true",
        "erp.saga.deadline.enabled=false",
        "erp.outbox.poll-interval=100ms",
        "erp.kafka.retry.interval-ms=100"
})
class SalesOrderStockSagaIntegrationTest {

    private static final Long GANGNAM = 102L;
    private static final Long SHIPPING_WAREHOUSE = 1L;
    private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);
    private static final Instant APPLIED_AT = Instant.parse("2026-12-14T03:00:01Z");

    @TestConfiguration
    static class KafkaTestConfig {

        // erp-infra kafka/topics.conf와 같은 토픽과 파티션 수. 브로커의 토픽 자동 생성에 기대지 않는다.
        @Bean
        NewTopic commandTopic() {
            return new NewTopic("erp.inventory.commands", 3, (short) 1);
        }

        @Bean
        NewTopic replyTopic() {
            return new NewTopic("erp.sales.replies", 3, (short) 1);
        }

        @Bean
        FakeInventory fakeInventory() {
            return new FakeInventory();
        }
    }

    static class FakeInventory {

        private final List<EventEnvelope<StockCommandPayload>> commands = new CopyOnWriteArrayList<>();

        @KafkaListener(topics = "erp.inventory.commands", groupId = "erp-inventory.sales-order")
        void onCommand(EventEnvelope<StockCommandPayload> command) {
            commands.add(command);
        }

        List<EventEnvelope<StockCommandPayload>> commandsOf(Long salesOrderId) {
            return commands.stream().filter(command -> command.aggregateId().equals(salesOrderId)).toList();
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ErpKafkaPublisher erpKafkaPublisher;

    @Autowired
    private SagaDeadlineMonitor sagaDeadlineMonitor;

    @Autowired
    private FakeInventory inventory;

    private Long orderId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM saga_instances");
        SalesOrder order = SalesOrder.builder()
                .orderNumber("SO-T-" + UUID.randomUUID().toString().substring(0, 8))
                .branchWarehouseId(GANGNAM)
                .branchWarehouseName("강남 지점")
                .shippingWarehouseId(SHIPPING_WAREHOUSE)
                .shippingWarehouseName("서울 창고")
                .desiredArrivalDate(LocalDate.of(2026, 12, 20))
                .requester(new Actor(20L, "이지점", "BRANCH_STAFF"))
                .requestedAt(Instant.parse("2026-12-14T01:00:00Z"))
                .lines(List.of(
                        new SalesOrderLineDraft(214L, "EN-FLT-001", "오일필터", "EA",
                                new BigDecimal("12000.00"), Urgency.NORMAL, 3L),
                        new SalesOrderLineDraft(215L, "BR-PAD-002", "브레이크 패드", "SET",
                                new BigDecimal("45000.00"), Urgency.URGENT, 2L)))
                .build();
        orderId = salesOrderRepository.save(order).getId();
    }

    @Test
    @DisplayName("승인하면 202와 APPROVING으로 바로 응답하고 출고 명령을 보내며, 완료 답장이 오면 APPROVED가 된다")
    void approvesWhenStockIsApplied() {
        MvcTestResult result = approve(0L);

        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVING");
        EventEnvelope<StockCommandPayload> command = nextCommand(1);
        assertThat(command.eventType()).isEqualTo(SalesOrderStockMessages.OUTBOUND_REQUESTED);
        assertThat(command.aggregateType()).isEqualTo(SalesOrderStockMessages.AGGREGATE_TYPE);
        assertThat(command.correlationId()).isEqualTo(sagaId());
        assertThat(command.payload().warehouseId()).isEqualTo(SHIPPING_WAREHOUSE);
        assertThat(command.payload().actorUserId()).isEqualTo(10L);
        assertThat(command.payload().lines()).containsExactly(
                new StockCommandPayload.Line(1, 214L, 3L), new StockCommandPayload.Line(2, 215L, 2L));
        assertThat(historyActions()).containsExactly("REQUEST");

        reply(command, SalesOrderStockMessages.OUTBOUND_COMPLETED, Map.of("appliedAt", APPLIED_AT.toString()));

        waitForStatus("APPROVED");
        Map<String, Object> row = orderRow();
        assertThat(row).containsEntry("approved_by_user_id", 10L).containsEntry("approved_by_name", "김본사");
        assertThat(((Timestamp) row.get("approved_at")).toInstant()).isEqualTo(APPLIED_AT);
        assertThat(historyActions()).containsExactly("REQUEST", "APPROVE");
        assertThat(sagaRow()).containsEntry("status", "COMPLETED");
    }

    @Test
    @DisplayName("재고 부족 답장이 오면 REQUESTED로 돌아가고, 실패 내용은 Saga에 남으며, 다시 승인할 수 있다")
    void revertsWhenStockIsInsufficient() {
        approve(0L);
        EventEnvelope<StockCommandPayload> command = nextCommand(1);

        reply(command, SalesOrderStockMessages.OUTBOUND_FAILED, Map.of(
                "errorCode", "STOCK_INSUFFICIENT",
                "message", "가용 재고가 부족합니다.",
                "lines", List.of(Map.of("lineNumber", 2, "itemId", 215, "availableQuantity", 1))));

        waitForStatus("REQUESTED");
        assertThat(orderRow().get("approved_at")).isNull();
        assertThat(historyActions()).containsExactly("REQUEST");
        assertThat(sagaRow()).containsEntry("status", "FAILED");
        assertThat((String) sagaRow().get("last_error")).contains("STOCK_INSUFFICIENT", "\"itemId\":215");

        assertThat(approve(2L)).hasStatus(HttpStatus.ACCEPTED);
        assertThat(nextCommand(2).eventId()).isNotEqualTo(command.eventId());
    }

    @Test
    @DisplayName("도착 확인하면 202와 RECEIVING, 완료 답장이 오면 도착 정보와 함께 RECEIVED가 된다")
    void receivesWhenStockIsApplied() {
        approveCompletely();
        LocalDate today = BusinessTime.dateOf(Instant.now());

        MvcTestResult result = receive(2L, today);

        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("RECEIVING");
        EventEnvelope<StockCommandPayload> command = nextCommand(2);
        assertThat(command.eventType()).isEqualTo(SalesOrderStockMessages.INBOUND_REQUESTED);
        assertThat(command.payload().warehouseId()).isEqualTo(GANGNAM);
        assertThat(command.payload().memo()).isEqualTo("포장 일부 파손");
        assertThat(orderRow().get("arrival_date")).isNull();

        reply(command, SalesOrderStockMessages.INBOUND_COMPLETED, Map.of("appliedAt", Instant.now().toString()));

        waitForStatus("RECEIVED");
        Map<String, Object> row = orderRow();
        assertThat(row.get("arrival_date")).hasToString(today.toString());
        assertThat(row).containsEntry("arrival_memo", "포장 일부 파손").containsEntry("received_by_user_id", 21L);
        assertThat(historyActions()).containsExactly("REQUEST", "APPROVE", "RECEIVE");
    }

    @Test
    @DisplayName("입고가 거절되면 승인 정보를 유지한 채 APPROVED로 돌아간다")
    void revertsWhenInboundIsRejected() {
        approveCompletely();
        receive(2L, BusinessTime.dateOf(Instant.now()));

        reply(nextCommand(2), SalesOrderStockMessages.INBOUND_FAILED,
                Map.of("errorCode", "STOCK_WAREHOUSE_INACTIVE", "message", "비활성 창고의 재고는 변경할 수 없습니다."));

        waitForStatus("APPROVED");
        assertThat(orderRow().get("approved_at")).isNotNull();
        assertThat(orderRow().get("arrival_date")).isNull();
    }

    @Test
    @DisplayName("도착일이 범위를 벗어나면 400이고 상태, Saga, 명령을 남기지 않는다")
    void rejectsInvalidArrivalDate() {
        approveCompletely();

        MvcTestResult result = receive(2L, BusinessTime.dateOf(Instant.now()).plusDays(1));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_ARRIVAL_DATE");
        assertThat(orderRow()).containsEntry("status", "APPROVED").containsEntry("version", 2L);
        assertThat(outboxCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("처리 중에는 승인, 반려, 취소를 할 수 없고 명령은 한 번만 나간다")
    void blocksActionsWhileApproving() {
        approve(0L);

        assertInvalidStatus(approve(1L));
        assertInvalidStatus(post(hqManager(), "reject", "{\"version\":1,\"reasonCode\":\"OUT_OF_STOCK\"}"));
        assertInvalidStatus(post(hqManager(), "cancel", "{\"version\":1,\"reasonCode\":\"INPUT_ERROR\"}"));

        assertThat(orderRow()).containsEntry("status", "APPROVING");
        assertThat(outboxCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("답장이 두 번 오거나 끝난 뒤 다른 답장이 와도 결과가 바뀌지 않는다")
    void ignoresDuplicateAndLateReplies() {
        approve(0L);
        EventEnvelope<StockCommandPayload> command = nextCommand(1);
        EventEnvelope<?> completed = EventEnvelope.replyTo(command, SalesOrderStockMessages.OUTBOUND_COMPLETED, 1,
                Map.of("appliedAt", APPLIED_AT.toString()), Instant.now());

        publish(completed);
        publish(completed);
        EventEnvelope<?> late = reply(command, SalesOrderStockMessages.OUTBOUND_FAILED,
                Map.of("errorCode", "STOCK_INSUFFICIENT", "message", "늦은 답장"));

        // 같은 주문의 답장은 같은 파티션이라 마지막 답장이 처리됐으면 앞의 답장도 모두 처리됐다.
        waitUntil(() -> inboxCount(late.eventId()) == 1);
        assertThat(orderRow()).containsEntry("status", "APPROVED").containsEntry("version", 2L);
        assertThat(historyActions()).containsExactly("REQUEST", "APPROVE");
        assertThat(sagaRow()).containsEntry("status", "COMPLETED");
    }

    @Test
    @DisplayName("기한까지 답장이 없으면 주문을 되돌리지 않고 같은 eventId와 내용으로 명령을 다시 보낸다")
    void resendsSameCommandAfterDeadline() {
        approve(0L);
        EventEnvelope<StockCommandPayload> first = nextCommand(1);
        assertThat(sagaDeadlineMonitor.checkOnce(() -> false)).isZero();
        jdbcTemplate.update("UPDATE saga_instances SET deadline_at = now() - interval '1 second' WHERE aggregate_id = ?",
                orderId);

        assertThat(sagaDeadlineMonitor.checkOnce(() -> false)).isEqualTo(1);

        EventEnvelope<StockCommandPayload> second = nextCommand(2);
        assertThat(second).isEqualTo(first);
        assertThat(orderRow()).containsEntry("status", "APPROVING");
        reply(second, SalesOrderStockMessages.OUTBOUND_COMPLETED, Map.of("appliedAt", APPLIED_AT.toString()));
        waitForStatus("APPROVED");
    }

    private void approveCompletely() {
        approve(0L);
        reply(nextCommand(1), SalesOrderStockMessages.OUTBOUND_COMPLETED, Map.of("appliedAt", APPLIED_AT.toString()));
        waitForStatus("APPROVED");
    }

    private MvcTestResult approve(long version) {
        return post(hqManager(), "approve", "{\"version\":" + version + "}");
    }

    private MvcTestResult receive(long version, LocalDate arrivalDate) {
        return post(SalesTestTokens.bearer(21L, "박지점", "BRANCH_MANAGER", GANGNAM), "receive", """
                {"version":%d,"arrivalDate":"%s","arrivalMemo":"포장 일부 파손"}
                """.formatted(version, arrivalDate));
    }

    private static String hqManager() {
        return SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null);
    }

    private MvcTestResult post(String authorization, String action, String body) {
        return mvc.post().uri("/api/v1/sales-orders/" + orderId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static void assertInvalidStatus(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_STATUS");
    }

    // 이 주문의 count번째 명령
    private EventEnvelope<StockCommandPayload> nextCommand(int count) {
        waitUntil(() -> inventory.commandsOf(orderId).size() >= count);
        return inventory.commandsOf(orderId).get(count - 1);
    }

    private EventEnvelope<?> reply(EventEnvelope<?> command, String eventType, Object payload) {
        EventEnvelope<?> reply = EventEnvelope.replyTo(command, eventType, 1, payload, Instant.now());
        publish(reply);
        return reply;
    }

    private void publish(EventEnvelope<?> reply) {
        erpKafkaPublisher.publish("erp.sales.replies", reply).join();
    }

    private Map<String, Object> orderRow() {
        return jdbcTemplate.queryForMap("SELECT * FROM sales_orders WHERE id = ?", orderId);
    }

    private Map<String, Object> sagaRow() {
        return jdbcTemplate.queryForMap("SELECT * FROM saga_instances WHERE aggregate_id = ? ORDER BY id DESC LIMIT 1",
                orderId);
    }

    private UUID sagaId() {
        return (UUID) sagaRow().get("saga_id");
    }

    private long outboxCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id = ?", Long.class,
                orderId);
    }

    private long inboxCount(UUID eventId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM inbox_events WHERE event_id = ?", Long.class, eventId);
    }

    private List<String> historyActions() {
        return jdbcTemplate.queryForList(
                "SELECT action FROM sales_order_histories WHERE sales_order_id = ? ORDER BY id", String.class, orderId);
    }

    private void waitForStatus(String status) {
        waitUntil(() -> status.equals(orderRow().get("status")));
    }

    private static void waitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("%s 안에 끝나지 않았습니다.", WAIT_LIMIT).isLessThan(deadline);
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }
    }
}
