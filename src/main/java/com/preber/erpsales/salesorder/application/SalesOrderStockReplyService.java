package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.inbox.InboxProcessor;
import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpcommon.saga.SagaInstance;
import com.preber.erpcommon.saga.SagaManager;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.messaging.SalesOrderStockMessages;
import com.preber.erpsales.salesorder.infra.messaging.StockCompletedPayload;
import com.preber.erpsales.salesorder.infra.messaging.StockFailedPayload;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inventory 답장으로 처리 중인 승인과 도착 확인을 끝낸다.
 * - 완료: 재고가 반영된 시각으로 APPROVED 또는 RECEIVED
 * - 실패: 재고가 바뀌지 않았으므로 처리 전 상태로 되돌리고, 실패 내용을 Saga에 남긴다.
 * 답장 처리 기록(Inbox), 주문, Saga를 한 트랜잭션에 저장한다. 같은 답장이 다시 오거나 이미 끝난 Saga의 답장이면 무시한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "erp.sales.stock-saga.enabled", havingValue = "true")
public class SalesOrderStockReplyService {

    private final InboxProcessor inboxProcessor;
    private final SagaManager sagaManager;
    private final SalesOrderRepository salesOrderRepository;
    private final JsonMapper jsonMapper;

    public void handle(EventEnvelope<JsonNode> reply) {
        inboxProcessor.process(SalesOrderStockMessages.REPLY_CONSUMER, reply, () -> {
            Optional<SagaInstance> saga = sagaManager.find(reply.correlationId()).filter(SagaInstance::isActive);
            if (saga.isEmpty()) {
                log.warn("진행 중인 Saga가 없는 재고 답장을 무시합니다. eventId={}, eventType={}, sagaId={}, salesOrderId={}",
                        reply.eventId(), reply.eventType(), reply.correlationId(), reply.aggregateId());
                return;
            }
            finish(saga.get(), reply);
        });
    }

    // 진행 중인 단계와 맞지 않는 답장이면 주문의 상태 전이가 막히고, 재시도 후 DLT로 간다.
    private void finish(SagaInstance saga, EventEnvelope<JsonNode> reply) {
        SalesOrder order = salesOrderRepository.findById(saga.getAggregateId())
                .orElseThrow(() -> new IllegalStateException("Saga의 발주가 없습니다. sagaId=" + saga.getSagaId()));
        SalesOrderStockSagaContext context = sagaManager.readContext(saga, SalesOrderStockSagaContext.class);
        switch (reply.eventType()) {
            case SalesOrderStockMessages.OUTBOUND_COMPLETED -> {
                order.approve(context.actor(), appliedAt(reply));
                sagaManager.complete(saga);
            }
            case SalesOrderStockMessages.INBOUND_COMPLETED -> {
                order.receive(context.actor(), context.arrivalDate(), context.arrivalMemo(), appliedAt(reply));
                sagaManager.complete(saga);
            }
            case SalesOrderStockMessages.OUTBOUND_FAILED -> {
                order.failApproval();
                fail(saga, reply);
            }
            case SalesOrderStockMessages.INBOUND_FAILED -> {
                order.failReceiving();
                fail(saga, reply);
            }
            default -> throw new IllegalStateException("알 수 없는 재고 답장입니다: " + reply.eventType());
        }
    }

    // 부족한 라인까지 나중에 다시 읽을 수 있도록 실패 payload를 JSON 그대로 남긴다.
    private void fail(SagaInstance saga, EventEnvelope<JsonNode> reply) {
        StockFailedPayload failure = jsonMapper.treeToValue(reply.payload(), StockFailedPayload.class);
        log.info("Inventory가 재고 반영을 거절했습니다. salesOrderId={}, eventType={}, errorCode={}",
                saga.getAggregateId(), reply.eventType(), failure.errorCode());
        sagaManager.fail(saga, reply.payload().toString());
    }

    private Instant appliedAt(EventEnvelope<JsonNode> reply) {
        StockCompletedPayload completed = jsonMapper.treeToValue(reply.payload(), StockCompletedPayload.class);
        return completed.appliedAt() == null ? reply.occurredAt().toInstant() : completed.appliedAt();
    }
}
