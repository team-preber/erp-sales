package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.kafka.producer.ErpKafkaPublisher;
import com.preber.erpcommon.saga.SagaDeadlineHandler;
import com.preber.erpcommon.saga.SagaInstance;
import com.preber.erpcommon.saga.SagaManager;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.messaging.SalesOrderStockMessages;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 답장이 기한까지 오지 않은 재고 반영
 * 재고가 이미 바뀌었을 수 있으므로 주문을 되돌리지 않고, 처음과 같은 eventId로 같은 명령을 다시 보낸다.
 * Inventory가 이미 처리한 명령이면 중복으로 걸러지고(답장은 이미 저장되어 있다), 처리하지 못한 명령이면 이번에 처리된다.
 * 답장이 올 때까지 erp.saga.deadline.recheck-interval마다 반복한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "erp.sales.stock-saga.enabled", havingValue = "true")
public class SalesOrderStockDeadlineHandler implements SagaDeadlineHandler {

    private static final long SEND_TIMEOUT_SECONDS = 30;

    private final SalesOrderRepository salesOrderRepository;
    private final SagaManager sagaManager;
    private final ErpKafkaPublisher erpKafkaPublisher;

    @Override
    public String sagaType() {
        return SalesOrderStockSagaService.SAGA_TYPE;
    }

    @Override
    public void onDeadline(SagaInstance saga) {
        SalesOrder order = salesOrderRepository.findWithLinesById(saga.getAggregateId())
                .orElseThrow(() -> new IllegalStateException("Saga의 발주가 없습니다. sagaId=" + saga.getSagaId()));
        SalesOrderStockSagaContext context = sagaManager.readContext(saga, SalesOrderStockSagaContext.class);
        log.warn("재고 답장이 오지 않아 같은 명령을 다시 보냅니다. salesOrderId={}, sagaId={}, commandType={}, requestedAt={}",
                order.getId(), saga.getSagaId(), context.commandType(), context.requestedAt());
        erpKafkaPublisher.publish(SalesOrderStockMessages.COMMAND_TOPIC, context.toCommand(order, saga.getSagaId()))
                .orTimeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join();
    }
}
