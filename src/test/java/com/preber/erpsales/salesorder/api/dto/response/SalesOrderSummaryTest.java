package com.preber.erpsales.salesorder.api.dto.response;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 픽스처 발주의 도착 희망일은 2026-12-20, 품목은 수량 3인 2행
 */
class SalesOrderSummaryTest {

    private static final LocalDate DESIRED = LocalDate.of(2026, 12, 20);
    private static final SalesUser REQUESTER = new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L);

    @Test
    @DisplayName("발주 헤더, 품목 수, 총 수량, 사용자가 할 수 있는 동작을 담는다")
    void mapsSummary() {
        SalesOrder order = requested(List.of(line(100L, Urgency.NORMAL), line(101L, Urgency.URGENT)));

        SalesOrderSummary summary = SalesOrderSummary.from(order, REQUESTER, LocalDate.of(2026, 12, 14));

        assertThat(summary.orderNumber()).isEqualTo("SO-2026-0001");
        assertThat(summary.status()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(summary.urgency()).isEqualTo(Urgency.URGENT);
        assertThat(summary.branchWarehouseId()).isEqualTo(2L);
        assertThat(summary.branchWarehouseName()).isEqualTo("강남지점");
        assertThat(summary.requestedByUserId()).isEqualTo(20L);
        assertThat(summary.requestedByName()).isEqualTo("이지점");
        assertThat(summary.desiredArrivalDate()).isEqualTo(DESIRED);
        assertThat(summary.lineCount()).isEqualTo(2);
        assertThat(summary.totalQuantity()).isEqualTo(6L);
        assertThat(summary.availableActions()).containsExactly(SalesOrderAction.CANCEL);
    }

    @Test
    @DisplayName("도착 희망일 당일은 지연이 아니다")
    void notOverdueOnDesiredDate() {
        SalesOrderSummary summary = SalesOrderSummary.from(requested(), REQUESTER, DESIRED);

        assertThat(summary.overdue()).isFalse();
        assertThat(summary.overdueDays()).isZero();
    }

    @Test
    @DisplayName("도착 희망일 다음 날이면 1일 지연")
    void overdueNextDay() {
        SalesOrderSummary summary = SalesOrderSummary.from(requested(), REQUESTER, DESIRED.plusDays(1));

        assertThat(summary.overdue()).isTrue();
        assertThat(summary.overdueDays()).isEqualTo(1L);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SalesOrderStatus.class, names = {"APPROVING", "APPROVED", "RECEIVING"})
    @DisplayName("승인된 발주와 처리 중인 발주도 도착 희망일이 지나면 지연이다")
    void overdueUntilReceived(SalesOrderStatus status) {
        SalesOrderSummary summary = SalesOrderSummary.from(
                inStatus(status), REQUESTER, DESIRED.plusDays(5));

        assertThat(summary.overdue()).isTrue();
        assertThat(summary.overdueDays()).isEqualTo(5L);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SalesOrderStatus.class, names = {"REJECTED", "CANCELED", "RECEIVED"})
    @DisplayName("종료된 발주는 도착 희망일이 지나도 지연이 아니다")
    void notOverdueWhenClosed(SalesOrderStatus status) {
        SalesOrderSummary summary = SalesOrderSummary.from(inStatus(status), REQUESTER, DESIRED.plusDays(5));

        assertThat(summary.overdue()).isFalse();
        assertThat(summary.overdueDays()).isZero();
    }
}
