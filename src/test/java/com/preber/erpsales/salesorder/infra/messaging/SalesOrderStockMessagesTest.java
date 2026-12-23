package com.preber.erpsales.salesorder.infra.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.salesorder.application.SalesOrderStockSagaContext;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inventory와 약속한 메시지 예시(contract/sales-order-stock)대로 명령을 만들고 답장을 읽는지 확인
 * 예시 파일을 바꾸면 Inventory도 함께 바꿔야 한다.
 */
class SalesOrderStockMessagesTest {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "outbound-requested, OUTBOUND_REQUESTED, COMMAND",
            "outbound-completed, OUTBOUND_COMPLETED, EVENT",
            "outbound-failed, OUTBOUND_FAILED, EVENT",
            "inbound-requested, INBOUND_REQUESTED, COMMAND",
            "inbound-completed, INBOUND_COMPLETED, EVENT",
            "inbound-failed, INBOUND_FAILED, EVENT"
    })
    @DisplayName("예시 메시지의 공통 필드는 약속한 이름과 버전을 쓴다")
    void examplesUseAgreedNames(String example, String eventType, String messageType) {
        JsonNode message = read(example);

        assertThat(message.get("eventType").asString()).isEqualTo(eventType);
        assertThat(message.get("messageType").asString()).isEqualTo(messageType);
        assertThat(message.get("aggregateType").asString()).isEqualTo(SalesOrderStockMessages.AGGREGATE_TYPE);
        assertThat(message.get("eventVersion").asInt()).isEqualTo(SalesOrderStockMessages.EVENT_VERSION);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "outbound-requested, outbound-completed",
            "outbound-requested, outbound-failed",
            "inbound-requested, inbound-completed",
            "inbound-requested, inbound-failed"
    })
    @DisplayName("답장은 명령의 correlationId와 주문 ID를 그대로 쓰고, causationId에 명령의 eventId를 넣는다")
    void repliesPointToTheirCommand(String commandExample, String replyExample) {
        JsonNode command = read(commandExample);
        JsonNode reply = read(replyExample);

        assertThat(reply.get("correlationId")).isEqualTo(command.get("correlationId"));
        assertThat(reply.get("aggregateId")).isEqualTo(command.get("aggregateId"));
        assertThat(reply.get("causationId")).isEqualTo(command.get("eventId"));
        assertThat(reply.get("eventId")).isNotEqualTo(command.get("eventId"));
    }

    @Test
    @DisplayName("승인 명령은 출고 창고, 승인자, 모든 라인을 담고 메모는 null이며, 예시 JSON과 전체가 같다")
    void writesOutboundCommand() {
        JsonNode example = read("outbound-requested");
        SalesOrderStockSagaContext context = new SalesOrderStockSagaContext(uuid(example, "eventId"),
                SalesOrderStockMessages.OUTBOUND_REQUESTED, Instant.parse("2026-12-14T03:00:00Z"),
                SalesOrderFixture.HQ_MANAGER, null, null);

        assertThat(toJson(context.toCommand(savedOrder(SalesOrderStatus.APPROVING), uuid(example, "correlationId"))))
                .isEqualTo(example);
    }

    @Test
    @DisplayName("도착 확인 명령은 지점 창고, 도착 확인자, 도착 메모, 모든 라인을 담고, 예시 JSON과 전체가 같다")
    void writesInboundCommand() {
        JsonNode example = read("inbound-requested");
        SalesOrderStockSagaContext context = new SalesOrderStockSagaContext(uuid(example, "eventId"),
                SalesOrderStockMessages.INBOUND_REQUESTED, Instant.parse("2026-12-15T05:00:00Z"),
                SalesOrderFixture.BRANCH_MANAGER, SalesOrderFixture.ARRIVAL_DATE, "포장 파손");

        assertThat(toJson(context.toCommand(savedOrder(SalesOrderStatus.RECEIVING), uuid(example, "correlationId"))))
                .isEqualTo(example);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "outbound-completed, 2026-12-14T03:00:01Z",
            "inbound-completed, 2026-12-15T05:00:01Z"
    })
    @DisplayName("완료 답장에서 재고 반영 시각을 읽고, Sales가 쓰지 않는 필드는 무시한다")
    void readsCompletedReply(String example, Instant appliedAt) {
        StockCompletedPayload payload = readPayload(example, StockCompletedPayload.class);

        assertThat(payload.appliedAt()).isEqualTo(appliedAt);
    }

    @Test
    @DisplayName("재고 부족 답장에서 부족한 라인과 가용 재고를 읽는다")
    void readsStockInsufficientReply() {
        StockFailedPayload payload = readPayload("outbound-failed", StockFailedPayload.class);

        assertThat(payload.isStockInsufficient()).isTrue();
        assertThat(payload.message()).isEqualTo("가용 재고가 부족합니다. 현재 재고를 다시 조회해 주세요.");
        assertThat(payload.lines()).containsExactly(new StockFailedPayload.Line(2, 101L, 1L));
    }

    @Test
    @DisplayName("라인과 상관없는 실패 답장은 lines가 없어도 빈 목록으로 읽는다")
    void readsFailedReplyWithoutLines() {
        StockFailedPayload payload = readPayload("inbound-failed", StockFailedPayload.class);

        assertThat(payload.isStockInsufficient()).isFalse();
        assertThat(payload.errorCode()).isEqualTo("STOCK_WAREHOUSE_INACTIVE");
        assertThat(payload.lines()).isEmpty();
    }

    private static SalesOrder savedOrder(SalesOrderStatus status) {
        SalesOrder order = SalesOrderFixture.inStatus(status);
        ReflectionTestUtils.setField(order, "id", 101L);
        return order;
    }

    private static UUID uuid(JsonNode message, String field) {
        return UUID.fromString(message.get(field).asString());
    }

    private static JsonNode toJson(Object payload) {
        return JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(payload));
    }

    private static <T> T readPayload(String example, Class<T> type) {
        return JSON_MAPPER.treeToValue(read(example).get("payload"), type);
    }

    private static JsonNode read(String example) {
        ClassPathResource resource = new ClassPathResource("contract/sales-order-stock/" + example + ".json");
        try (InputStream in = resource.getInputStream()) {
            return JSON_MAPPER.readTree(in);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
