package com.preber.erpsales.salesorder.domain;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.ARRIVAL_DATE;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_STAFF;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.RECEIVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.REQUESTED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SalesOrderTest {

    private static final Instant ACTED_AT = Instant.parse("2026-12-14T05:00:00Z");

    private static void assertErrorCode(Throwable thrown, SalesErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    private static SalesOrderHistory lastHistory(SalesOrder salesOrder) {
        List<SalesOrderHistory> histories = salesOrder.getHistories();
        return histories.get(histories.size() - 1);
    }

    private static void assertHistory(
            SalesOrderHistory history,
            SalesOrderAction action,
            SalesOrderStatus previousStatus,
            SalesOrderStatus newStatus,
            Actor actor,
            Instant createdAt
    ) {
        assertThat(history.getAction()).isEqualTo(action);
        assertThat(history.getPreviousStatus()).isEqualTo(previousStatus);
        assertThat(history.getNewStatus()).isEqualTo(newStatus);
        assertThat(history.getActorUserId()).isEqualTo(actor.userId());
        assertThat(history.getActorName()).isEqualTo(actor.name());
        assertThat(history.getActorRole()).isEqualTo(actor.role());
        assertThat(history.getCreatedAt()).isEqualTo(createdAt);
    }

    @Nested
    @DisplayName("발주 요청 등록")
    class Create {

        @Test
        @DisplayName("새 발주는 REQUESTED이고 요청자 스냅샷과 요청 시각을 가진다")
        void createsRequestedOrder() {
            SalesOrder salesOrder = requested();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
            assertThat(salesOrder.getRequestedByUserId()).isEqualTo(BRANCH_STAFF.userId());
            assertThat(salesOrder.getRequestedByName()).isEqualTo(BRANCH_STAFF.name());
            assertThat(salesOrder.getRequestedAt()).isEqualTo(REQUESTED_AT);
            assertThat(salesOrder.getApprovedByUserId()).isNull();
            assertThat(salesOrder.getReceivedByUserId()).isNull();
        }

        @Test
        @DisplayName("라인 번호는 입력 순서대로 1부터 부여된다")
        void assignsLineNumbersInOrder() {
            SalesOrder salesOrder = requested(List.of(
                    line(300L, Urgency.NORMAL), line(100L, Urgency.NORMAL), line(200L, Urgency.NORMAL)));

            assertThat(salesOrder.getLines())
                    .extracting(SalesOrderLine::getLineNumber, SalesOrderLine::getItemId)
                    .containsExactly(
                            tuple(1, 300L),
                            tuple(2, 100L),
                            tuple(3, 200L));
        }

        @Test
        @DisplayName("긴급 라인이 하나라도 있으면 헤더 긴급도는 URGENT")
        void urgentWhenAnyLineIsUrgent() {
            SalesOrder salesOrder = requested(List.of(line(100L, Urgency.NORMAL), line(101L, Urgency.URGENT)));

            assertThat(salesOrder.getUrgency()).isEqualTo(Urgency.URGENT);
        }

        @Test
        @DisplayName("긴급 라인이 없으면 헤더 긴급도는 NORMAL")
        void normalWhenNoLineIsUrgent() {
            SalesOrder salesOrder = requested();

            assertThat(salesOrder.getUrgency()).isEqualTo(Urgency.NORMAL);
        }

        @Test
        @DisplayName("등록하면 REQUEST 이력 1건이 요청 시각으로 남는다")
        void recordsRequestHistory() {
            SalesOrder salesOrder = requested();

            assertThat(salesOrder.getHistories()).hasSize(1);
            assertHistory(salesOrder.getHistories().get(0), SalesOrderAction.REQUEST,
                    null, SalesOrderStatus.REQUESTED, BRANCH_STAFF, REQUESTED_AT);
        }

        @Test
        @DisplayName("라인과 이력 목록은 밖에서 수정할 수 없다")
        void exposesUnmodifiableCollections() {
            SalesOrder salesOrder = requested();

            Throwable linesThrown = catchThrowable(() -> salesOrder.getLines().clear());
            Throwable historiesThrown = catchThrowable(() -> salesOrder.getHistories().clear());

            assertThat(linesThrown).isInstanceOf(UnsupportedOperationException.class);
            assertThat(historiesThrown).isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Nested
    @DisplayName("허용된 상태 전이")
    class AllowedTransition {

        @Test
        @DisplayName("REQUESTED 발주를 승인하면 APPROVED, 승인자 스냅샷과 APPROVE 이력이 남는다")
        void approves() {
            SalesOrder salesOrder = requested();

            salesOrder.approve(HQ_MANAGER, APPROVED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
            assertThat(salesOrder.getApprovedByUserId()).isEqualTo(HQ_MANAGER.userId());
            assertThat(salesOrder.getApprovedByName()).isEqualTo(HQ_MANAGER.name());
            assertThat(salesOrder.getApprovedAt()).isEqualTo(APPROVED_AT);
            assertThat(salesOrder.getHistories()).hasSize(2);
            assertHistory(lastHistory(salesOrder), SalesOrderAction.APPROVE,
                    SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVED, HQ_MANAGER, APPROVED_AT);
        }

        @Test
        @DisplayName("REQUESTED 발주를 반려하면 REJECTED, 사유 코드와 메모가 REJECT 이력에 남는다")
        void rejects() {
            SalesOrder salesOrder = requested();

            salesOrder.reject(HQ_MANAGER, "OTHER", "재고 부족으로 다음 주 재요청 바랍니다", ACTED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REJECTED);
            assertThat(salesOrder.getApprovedByUserId()).isNull();
            SalesOrderHistory history = lastHistory(salesOrder);
            assertHistory(history, SalesOrderAction.REJECT,
                    SalesOrderStatus.REQUESTED, SalesOrderStatus.REJECTED, HQ_MANAGER, ACTED_AT);
            assertThat(history.getReasonCode()).isEqualTo("OTHER");
            assertThat(history.getMemo()).isEqualTo("재고 부족으로 다음 주 재요청 바랍니다");
        }

        @Test
        @DisplayName("REQUESTED 발주를 취소하면 CANCELED, 사유 코드가 CANCEL 이력에 남는다")
        void cancels() {
            SalesOrder salesOrder = requested();

            salesOrder.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, ACTED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
            SalesOrderHistory history = lastHistory(salesOrder);
            assertHistory(history, SalesOrderAction.CANCEL,
                    SalesOrderStatus.REQUESTED, SalesOrderStatus.CANCELED, BRANCH_STAFF, ACTED_AT);
            assertThat(history.getReasonCode()).isEqualTo("CHANGED_PLAN");
            assertThat(history.getMemo()).isNull();
        }

        @Test
        @DisplayName("APPROVED 발주를 도착 확인하면 RECEIVED, 도착 정보와 확인자 스냅샷, RECEIVE 이력이 남는다")
        void receives() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.APPROVED);

            salesOrder.receive(BRANCH_MANAGER, ARRIVAL_DATE, "박스 1개 파손", RECEIVED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
            assertThat(salesOrder.getArrivalDate()).isEqualTo(ARRIVAL_DATE);
            assertThat(salesOrder.getArrivalMemo()).isEqualTo("박스 1개 파손");
            assertThat(salesOrder.getReceivedByUserId()).isEqualTo(BRANCH_MANAGER.userId());
            assertThat(salesOrder.getReceivedByName()).isEqualTo(BRANCH_MANAGER.name());
            assertThat(salesOrder.getReceivedAt()).isEqualTo(RECEIVED_AT);
            assertThat(salesOrder.getHistories()).hasSize(3);
            assertHistory(lastHistory(salesOrder), SalesOrderAction.RECEIVE,
                    SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVED, BRANCH_MANAGER, RECEIVED_AT);
        }
    }

    @Nested
    @DisplayName("재고 반영 결과를 기다리는 처리 중 상태")
    class InProgress {

        @Test
        @DisplayName("승인 처리를 시작하면 APPROVING, 승인 정보와 이력은 아직 남지 않는다")
        void startsApproval() {
            SalesOrder salesOrder = requested();

            salesOrder.startApproval();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
            assertThat(salesOrder.getApprovedByUserId()).isNull();
            assertThat(salesOrder.getApprovedAt()).isNull();
            assertThat(salesOrder.getHistories()).hasSize(1);
        }

        @Test
        @DisplayName("출고가 끝나면 APPROVED, 이력의 이전 상태는 REQUESTED로 앞 이력과 이어진다")
        void completesApproval() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.APPROVING);

            salesOrder.approve(HQ_MANAGER, APPROVED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
            assertThat(salesOrder.getApprovedByUserId()).isEqualTo(HQ_MANAGER.userId());
            assertThat(salesOrder.getHistories()).hasSize(2);
            assertHistory(lastHistory(salesOrder), SalesOrderAction.APPROVE,
                    SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVED, HQ_MANAGER, APPROVED_AT);
        }

        @Test
        @DisplayName("출고에 실패하면 REQUESTED로 돌아가고 다시 승인, 반려, 취소할 수 있다")
        void failsApproval() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.APPROVING);

            salesOrder.failApproval();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
            assertThat(salesOrder.getHistories()).hasSize(1);
            salesOrder.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, ACTED_AT);
            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
        }

        @Test
        @DisplayName("도착 처리를 시작하면 RECEIVING, 도착 정보와 이력은 아직 남지 않는다")
        void startsReceiving() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.APPROVED);

            salesOrder.startReceiving();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVING);
            assertThat(salesOrder.getArrivalDate()).isNull();
            assertThat(salesOrder.getReceivedAt()).isNull();
            assertThat(salesOrder.getHistories()).hasSize(2);
        }

        @Test
        @DisplayName("입고가 끝나면 RECEIVED, 이력의 이전 상태는 APPROVED로 앞 이력과 이어진다")
        void completesReceiving() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.RECEIVING);

            salesOrder.receive(BRANCH_MANAGER, ARRIVAL_DATE, null, RECEIVED_AT);

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
            assertHistory(lastHistory(salesOrder), SalesOrderAction.RECEIVE,
                    SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVED, BRANCH_MANAGER, RECEIVED_AT);
        }

        @Test
        @DisplayName("입고에 실패하면 승인 정보를 유지한 채 APPROVED로 돌아간다")
        void failsReceiving() {
            SalesOrder salesOrder = inStatus(SalesOrderStatus.RECEIVING);

            salesOrder.failReceiving();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
            assertThat(salesOrder.getApprovedAt()).isEqualTo(APPROVED_AT);
            assertThat(salesOrder.getHistories()).hasSize(2);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = "REQUESTED", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("REQUESTED가 아니면 승인 처리를 시작할 수 없다")
        void rejectsStartApproval(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            assertErrorCode(catchThrowable(salesOrder::startApproval), SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = "APPROVED", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("APPROVED가 아니면 도착 처리를 시작할 수 없다")
        void rejectsStartReceiving(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            assertErrorCode(catchThrowable(salesOrder::startReceiving), SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = "APPROVING", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("APPROVING이 아니면 승인 실패로 되돌릴 수 없다")
        void rejectsFailApproval(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            assertErrorCode(catchThrowable(salesOrder::failApproval), SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = "RECEIVING", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("RECEIVING이 아니면 도착 실패로 되돌릴 수 없다")
        void rejectsFailReceiving(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            assertErrorCode(catchThrowable(salesOrder::failReceiving), SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }
    }

    @Nested
    @DisplayName("허용되지 않는 상태 전이")
    class InvalidTransition {

        @ParameterizedTest(name = "{0} 발주는 승인할 수 없다")
        @EnumSource(value = SalesOrderStatus.class, names = {"REQUESTED", "APPROVING"}, mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("REQUESTED, APPROVING이 아닌 발주를 승인하면 INVALID_STATUS")
        void rejectsApprove(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);
            int historyCount = salesOrder.getHistories().size();

            Throwable thrown = catchThrowable(() -> salesOrder.approve(HQ_MANAGER, ACTED_AT));

            assertErrorCode(thrown, SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
            assertThat(salesOrder.getHistories()).hasSize(historyCount);
        }

        @ParameterizedTest(name = "{0} 발주는 반려할 수 없다")
        @EnumSource(value = SalesOrderStatus.class, names = "REQUESTED", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("REQUESTED가 아닌 발주를 반려하면 INVALID_STATUS")
        void rejectsReject(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            Throwable thrown = catchThrowable(() -> salesOrder.reject(HQ_MANAGER, "OUT_OF_STOCK", null, ACTED_AT));

            assertErrorCode(thrown, SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }

        @ParameterizedTest(name = "{0} 발주는 취소할 수 없다")
        @EnumSource(value = SalesOrderStatus.class, names = "REQUESTED", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("REQUESTED가 아닌 발주를 취소하면 INVALID_STATUS")
        void rejectsCancel(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            Throwable thrown = catchThrowable(() -> salesOrder.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, ACTED_AT));

            assertErrorCode(thrown, SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }

        @ParameterizedTest(name = "{0} 발주는 도착 확인할 수 없다")
        @EnumSource(value = SalesOrderStatus.class, names = {"APPROVED", "RECEIVING"}, mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("APPROVED, RECEIVING이 아닌 발주를 도착 확인하면 INVALID_STATUS")
        void rejectsReceive(SalesOrderStatus status) {
            SalesOrder salesOrder = inStatus(status);

            Throwable thrown = catchThrowable(
                    () -> salesOrder.receive(BRANCH_MANAGER, ARRIVAL_DATE, null, ACTED_AT));

            assertErrorCode(thrown, SalesErrorCode.INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(status);
        }
    }
}
