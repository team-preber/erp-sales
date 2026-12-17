package com.preber.erpsales.salesorder.api.dto.response;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.ARRIVAL_DATE;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.RECEIVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.REQUESTED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SalesOrderDetailTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final SalesUser BRANCH_MANAGER = new SalesUser(21L, "박지점", "BRANCH_MANAGER", 2L);

    @Test
    @DisplayName("라인 금액은 수량과 단가를 곱한 값이고, 단가와 함께 내려준다")
    void calculatesLineAmount() {
        SalesOrder order = requested(List.of(
                new SalesOrderLineDraft(214L, "EN-FLT-001", "오일필터", "EA", new BigDecimal("12000.00"), Urgency.NORMAL, 3L),
                new SalesOrderLineDraft(215L, "BR-PAD-002", "브레이크 패드", "SET", new BigDecimal("45000.50"), Urgency.URGENT, 2L)));

        SalesOrderDetail detail = SalesOrderDetail.from(order, BRANCH_MANAGER, TODAY);

        assertThat(detail.lines().get(0).unitPrice()).isEqualByComparingTo("12000.00");
        assertThat(detail.lines().get(0).lineAmount()).isEqualByComparingTo("36000.00");
        assertThat(detail.lines().get(1).lineAmount()).isEqualByComparingTo("90001.00");
        assertThat(detail.lines().get(1).itemSku()).isEqualTo("BR-PAD-002");
        assertThat(detail.lines().get(1).unit()).isEqualTo("SET");
        assertThat(detail.lines().get(1).urgency()).isEqualTo(Urgency.URGENT);
    }

    @Test
    @DisplayName("요약 필드는 SalesOrderSummary와 같은 값이다")
    void sharesSummaryFields() {
        SalesOrder order = inStatus(SalesOrderStatus.APPROVED);

        SalesOrderDetail detail = SalesOrderDetail.from(order, BRANCH_MANAGER, TODAY);
        SalesOrderSummary summary = SalesOrderSummary.from(order, BRANCH_MANAGER, TODAY);

        assertThat(detail.overdue()).isEqualTo(summary.overdue());
        assertThat(detail.overdueDays()).isEqualTo(summary.overdueDays());
        assertThat(detail.lineCount()).isEqualTo(summary.lineCount());
        assertThat(detail.totalQuantity()).isEqualTo(summary.totalQuantity());
        assertThat(detail.availableActions()).isEqualTo(summary.availableActions())
                .containsExactly(SalesOrderAction.RECEIVE);
    }

    @Test
    @DisplayName("요청 상태에서는 승인, 도착 확인 필드가 null이고 이력은 REQUEST 1건")
    void leavesLaterFieldsNullWhenRequested() {
        SalesOrderDetail detail = SalesOrderDetail.from(requested(), BRANCH_MANAGER, TODAY);

        assertThat(detail.shippingWarehouseId()).isEqualTo(1L);
        assertThat(detail.shippingWarehouseName()).isEqualTo("본사 중앙창고");
        assertThat(detail.requestMemo()).isEqualTo("주말 전 도착 부탁드립니다");
        assertThat(detail.approvedByUserId()).isNull();
        assertThat(detail.approvedByName()).isNull();
        assertThat(detail.approvedAt()).isNull();
        assertThat(detail.arrivalDate()).isNull();
        assertThat(detail.arrivalMemo()).isNull();
        assertThat(detail.receivedByUserId()).isNull();
        assertThat(detail.receivedByName()).isNull();
        assertThat(detail.receivedAt()).isNull();
        assertThat(detail.histories()).singleElement().satisfies(history -> {
            assertThat(history.action()).isEqualTo(SalesOrderAction.REQUEST);
            assertThat(history.previousStatus()).isNull();
            assertThat(history.newStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
            assertThat(history.actorName()).isEqualTo("이지점");
            assertThat(history.actorRole()).isEqualTo("BRANCH_STAFF");
            assertThat(history.createdAt()).isEqualTo(REQUESTED_AT);
        });
    }

    @Test
    @DisplayName("도착 완료 상태에서는 승인자와 도착 확인자, 도착일이 채워진다")
    void fillsFieldsWhenReceived() {
        SalesOrderDetail detail = SalesOrderDetail.from(inStatus(SalesOrderStatus.RECEIVED), BRANCH_MANAGER, TODAY);

        assertThat(detail.approvedByUserId()).isEqualTo(10L);
        assertThat(detail.approvedByName()).isEqualTo("김본사");
        assertThat(detail.approvedAt()).isEqualTo(APPROVED_AT);
        assertThat(detail.arrivalDate()).isEqualTo(ARRIVAL_DATE);
        assertThat(detail.receivedByUserId()).isEqualTo(21L);
        assertThat(detail.receivedByName()).isEqualTo("박지점");
        assertThat(detail.receivedAt()).isEqualTo(RECEIVED_AT);
        assertThat(detail.histories()).extracting(SalesOrderDetail.History::action)
                .containsExactly(SalesOrderAction.REQUEST, SalesOrderAction.APPROVE, SalesOrderAction.RECEIVE);
    }

    @Test
    @DisplayName("반려 이력에는 사유 코드와 메모가 담긴다")
    void includesRejectReason() {
        SalesOrder order = requested();
        order.reject(new Actor(10L, "김본사", "HQ_MANAGER"),
                "OUT_OF_STOCK", "출고 창고 재고 부족", APPROVED_AT);

        SalesOrderDetail detail = SalesOrderDetail.from(order, BRANCH_MANAGER, TODAY);

        SalesOrderDetail.History reject = detail.histories().get(1);
        assertThat(reject.action()).isEqualTo(SalesOrderAction.REJECT);
        assertThat(reject.previousStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(reject.newStatus()).isEqualTo(SalesOrderStatus.REJECTED);
        assertThat(reject.reasonCode()).isEqualTo("OUT_OF_STOCK");
        assertThat(reject.memo()).isEqualTo("출고 창고 재고 부족");
        assertThat(detail.approvedAt()).isNull();
        assertThat(detail.availableActions()).isEmpty();
    }
}
