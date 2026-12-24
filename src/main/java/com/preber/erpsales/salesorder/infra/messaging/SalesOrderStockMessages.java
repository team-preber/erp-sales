package com.preber.erpsales.salesorder.infra.messaging;

import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 판매 주문 재고 Saga에서 Inventory와 주고받는 메시지의 토픽과 이름
 * 이벤트 이름은 구매 주문 입고와 함께 쓰고, 어느 주문인지는 aggregateType으로 구분한다.
 *
 * <pre>
 * 승인     : OutboundRequested -> OutboundCompleted 또는 OutboundFailed (출고 창고 재고 차감)
 * 도착 확인: InboundRequested  -> InboundCompleted  또는 InboundFailed  (지점 창고 재고 증가)
 * </pre>
 *
 * 메시지 예시는 src/test/resources/contract/sales-order-stock 에 있다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SalesOrderStockMessages {

    // 토픽 (erp-infra kafka/topics.conf와 같은 이름)
    public static final String COMMAND_TOPIC = "erp.inventory.commands";
    public static final String REPLY_TOPIC = "erp.sales.replies";

    // 답장 컨슈머 그룹. Inbox의 소비자 이름으로도 쓴다.
    public static final String REPLY_CONSUMER = "erp-sales.stock-reply";

    public static final String AGGREGATE_TYPE = "SalesOrder";
    public static final int EVENT_VERSION = 1;

    // 승인(출고)
    public static final String OUTBOUND_REQUESTED = "OutboundRequested";
    public static final String OUTBOUND_COMPLETED = "OutboundCompleted";
    public static final String OUTBOUND_FAILED = "OutboundFailed";

    // 도착 확인(입고)
    public static final String INBOUND_REQUESTED = "InboundRequested";
    public static final String INBOUND_COMPLETED = "InboundCompleted";
    public static final String INBOUND_FAILED = "InboundFailed";

    private static final Set<String> REPLIES =
            Set.of(OUTBOUND_COMPLETED, OUTBOUND_FAILED, INBOUND_COMPLETED, INBOUND_FAILED);

    public static boolean isReply(String eventType) {
        return REPLIES.contains(eventType);
    }
}
