package com.preber.erpsales.salesorder.infra.messaging;

import com.preber.erpcommon.kafka.event.EventEnvelope;
import com.preber.erpsales.salesorder.application.SalesOrderStockReplyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Inventory 재고 답장 수신. 실패하면 공통 설정대로 재시도한 뒤 erp.sales.replies-dlt로 보낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "erp.sales.stock-saga.enabled", havingValue = "true")
public class SalesOrderStockReplyListener {

    private final SalesOrderStockReplyService salesOrderStockReplyService;

    // eventType마다 payload 모양이 달라 JsonNode로 받고, 읽는 쪽에서 변환한다.
    @KafkaListener(topics = SalesOrderStockMessages.REPLY_TOPIC, groupId = SalesOrderStockMessages.REPLY_CONSUMER)
    void onReply(EventEnvelope<JsonNode> reply) {
        if (!SalesOrderStockMessages.isReply(reply.eventType())) {
            log.warn("처리하지 않는 답장을 건너뜁니다. eventId={}, eventType={}", reply.eventId(), reply.eventType());
            return;
        }
        salesOrderStockReplyService.handle(reply);
    }
}
