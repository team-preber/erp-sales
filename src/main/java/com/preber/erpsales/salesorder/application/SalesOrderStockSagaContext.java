package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.kafka.event.MessageType;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.infra.messaging.SalesOrderStockMessages;
import com.preber.erpsales.salesorder.infra.messaging.StockCommandPayload;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * 답장이 왔을 때 승인이나 도착 확인을 마치고, 답장이 늦을 때 같은 명령을 다시 만들기 위해 Saga에 저장하는 값
 *
 * @param commandId   명령의 eventId. 다시 보낼 때도 같은 값을 써야 Inventory가 중복으로 걸러 재고를 한 번만 바꾼다
 * @param commandType OUTBOUND_REQUESTED 또는 INBOUND_REQUESTED
 * @param requestedAt 사용자가 승인 또는 도착 확인을 요청한 시각
 * @param actor       승인자 또는 도착 확인자
 * @param arrivalDate 도착 확인만. 승인은 null
 * @param arrivalMemo 도착 확인만. 승인은 null
 */
public record SalesOrderStockSagaContext(
        UUID commandId,
        String commandType,
        Instant requestedAt,
        Actor actor,
        LocalDate arrivalDate,
        String arrivalMemo
) {

    // Outbox는 시각을 DB 정밀도(마이크로초)로 저장한다. 다시 보내는 명령도 처음 명령과 완전히 같도록 맞춘다.
    public SalesOrderStockSagaContext {
        requestedAt = requestedAt.truncatedTo(ChronoUnit.MICROS);
    }

    public static SalesOrderStockSagaContext approval(Actor approver, Instant requestedAt) {
        return new SalesOrderStockSagaContext(UUID.randomUUID(), SalesOrderStockMessages.OUTBOUND_REQUESTED,
                requestedAt, approver, null, null);
    }

    public static SalesOrderStockSagaContext receiving(Actor receiver, LocalDate arrivalDate, String arrivalMemo,
                                                       Instant requestedAt) {
        return new SalesOrderStockSagaContext(UUID.randomUUID(), SalesOrderStockMessages.INBOUND_REQUESTED,
                requestedAt, receiver, arrivalDate, arrivalMemo);
    }

    // 처리 중인 주문의 창고와 라인은 바뀌지 않으므로 언제 만들어도 내용이 같다.
    public EventEnvelope<StockCommandPayload> toCommand(SalesOrder order, UUID sagaId) {
        StockCommandPayload payload = switch (commandType) {
            case SalesOrderStockMessages.OUTBOUND_REQUESTED -> StockCommandPayload.outbound(order, actor.userId());
            case SalesOrderStockMessages.INBOUND_REQUESTED ->
                    StockCommandPayload.inbound(order, actor.userId(), arrivalMemo);
            default -> throw new IllegalStateException("알 수 없는 재고 명령입니다: " + commandType);
        };
        // EventEnvelope.command는 eventId를 새로 만들어 재전송에 쓸 수 없다.
        return new EventEnvelope<>(commandId, commandType, SalesOrderStockMessages.EVENT_VERSION, MessageType.COMMAND,
                SalesOrderStockMessages.AGGREGATE_TYPE, order.getId(), null,
                requestedAt.atZone(EventEnvelope.BUSINESS_ZONE).toOffsetDateTime(), sagaId, null, payload);
    }
}
