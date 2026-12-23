package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.outbox.OutboxEventWriter;
import com.preber.erpcommon.saga.SagaInstance;
import com.preber.erpcommon.saga.SagaManager;
import com.preber.erpcommon.saga.SagaStart;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.messaging.SalesOrderStockMessages;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 메시지로 재고를 반영하는 승인과 도착 확인
 * 주문을 처리 중 상태로 바꾸고, Saga와 Inventory에 보낼 명령(Outbox)을 한 트랜잭션에 저장한 뒤 바로 응답한다.
 * 결과는 SalesOrderStockReplyService가 답장을 받아 반영한다.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "erp.sales.stock-saga.enabled", havingValue = "true")
public class SalesOrderStockSagaService implements SalesOrderStockTransition {

    // 승인과 도착 확인이 같은 유형을 써서 한 주문에 재고 반영이 하나만 진행되게 한다.
    static final String SAGA_TYPE = "SALES_ORDER_STOCK";

    // 이 시간 안에 답장이 없으면 SalesOrderStockDeadlineHandler가 같은 명령을 다시 보낸다.
    private static final Duration REPLY_TIMEOUT = Duration.ofMinutes(1);

    private final SalesOrderRepository salesOrderRepository;
    private final SagaManager sagaManager;
    private final OutboxEventWriter outboxEventWriter;
    private final Clock clock;

    @Override
    @Transactional
    public SalesOrderSummary approve(Long salesOrderId, ApproveSalesOrderRequest request, SalesUser user) {
        Instant now = clock.instant();
        SalesOrder order = SalesOrderChangeGuard.load(
                salesOrderRepository, salesOrderId, request.version(), SalesOrderAction.APPROVE, user);
        order.startApproval();
        requestStock(order, SalesOrderStockSagaContext.approval(user.toActor(), now));
        return SalesOrderSummary.from(order, user, BusinessTime.dateOf(now));
    }

    @Override
    @Transactional
    public SalesOrderSummary receive(Long salesOrderId, ReceiveSalesOrderRequest request, SalesUser user) {
        Instant now = clock.instant();
        SalesOrder order = SalesOrderChangeGuard.load(
                salesOrderRepository, salesOrderId, request.version(), SalesOrderAction.RECEIVE, user);
        order.startReceiving();
        SalesOrderChangeGuard.validateArrivalDate(order, request.arrivalDate(), now);
        requestStock(order, SalesOrderStockSagaContext.receiving(
                user.toActor(), request.arrivalDate(), request.arrivalMemo(), now));
        return SalesOrderSummary.from(order, user, BusinessTime.dateOf(now));
    }

    private void requestStock(SalesOrder order, SalesOrderStockSagaContext context) {
        // 다른 사용자가 먼저 바꿨으면 Saga를 만들기 전에 409 VERSION_CONFLICT로 끝나도록 상태부터 반영한다.
        salesOrderRepository.saveAndFlush(order);
        SagaInstance saga = sagaManager.start(new SagaStart(SAGA_TYPE, SalesOrderStockMessages.AGGREGATE_TYPE,
                order.getId(), context.commandType(), context, REPLY_TIMEOUT));
        outboxEventWriter.write(SalesOrderStockMessages.COMMAND_TOPIC, context.toCommand(order, saga.getSagaId()));
    }
}
