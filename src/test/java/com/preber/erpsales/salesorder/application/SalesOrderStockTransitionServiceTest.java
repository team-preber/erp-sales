package com.preber.erpsales.salesorder.application;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderHistory;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.exception.InsufficientStockException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockRequest;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockWriter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * 픽스처 발주: id 7, 강남(지점 창고 2), 출고 창고 1, 요청자 20, 라인 1(부품 100, 3개)과 2(부품 101, 3개)
 * 승인 시각 2026-12-14T03:00Z(서울 12-14), 지금 2026-12-16T15:30Z(서울 12-17 00:30)
 */
@ExtendWith(MockitoExtension.class)
class SalesOrderStockTransitionServiceTest {

    private static final Long ORDER_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-12-16T15:30:00Z");
    private static final LocalDate APPROVED_DATE = LocalDate.of(2026, 12, 14);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);
    private static final SalesUser HQ_MANAGER = new SalesUser(10L, "김본사", "HQ_MANAGER", null);
    private static final SalesUser REQUESTER = new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L);
    private static final SalesUser JAMSIL_MANAGER = new SalesUser(31L, "최잠실", "BRANCH_MANAGER", 3L);
    private static final List<SalesOrderStockRequest.Line> LINES = List.of(
            new SalesOrderStockRequest.Line(1, 100L, 3L), new SalesOrderStockRequest.Line(2, 101L, 3L));

    @Mock
    private SalesOrderRepository salesOrderRepository;

    @Mock
    private SalesOrderStockWriter salesOrderStockWriter;

    private PlatformTransactionManager transactionManager;
    private SalesOrderStockTransitionService service;

    @BeforeEach
    void setUp() {
        transactionManager = mock(PlatformTransactionManager.class);
        service = new SalesOrderStockTransitionService(salesOrderRepository, salesOrderStockWriter,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static SalesOrder withState(SalesOrder order, long version) {
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        ReflectionTestUtils.setField(order, "version", version);
        return order;
    }

    // 읽기 단계와 쓰기 단계가 같은 발주(같은 version)를 본다.
    private SalesOrder givenOrder(SalesOrder order) {
        withState(order, 0L);
        given(salesOrderRepository.findWithLinesById(ORDER_ID)).willReturn(Optional.of(order));
        return order;
    }

    private static void assertErrorCode(ThrowingCallable call, SalesErrorCode code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
    }

    private void assertNoStockCall() {
        then(salesOrderStockWriter).shouldHaveNoInteractions();
    }

    @Nested
    @DisplayName("승인 (SO-05)")
    class Approve {

        private final ApproveSalesOrderRequest request = new ApproveSalesOrderRequest(0L);

        @Test
        @DisplayName("출고 창고 재고를 반영한 뒤 APPROVED로 바꾸고 승인자, 시각, 이력을 남긴다")
        void approves() {
            SalesOrder order = givenOrder(requested());

            SalesOrderSummary summary = service.approve(ORDER_ID, request, HQ_MANAGER);

            then(salesOrderStockWriter).should().ship(
                    new SalesOrderStockRequest(ORDER_ID, "SO-2026-0001", 1L, 10L, null, LINES));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
            assertThat(order.getApprovedByUserId()).isEqualTo(10L);
            assertThat(order.getApprovedByName()).isEqualTo("김본사");
            assertThat(order.getApprovedAt()).isEqualTo(NOW);
            SalesOrderHistory history = order.getHistories().getLast();
            assertThat(history.getAction()).isEqualTo(SalesOrderAction.APPROVE);
            assertThat(history.getActorRole()).isEqualTo("HQ_MANAGER");
            assertThat(summary.status()).isEqualTo(SalesOrderStatus.APPROVED);
            assertThat(summary.availableActions()).isEmpty();
        }

        @Test
        @DisplayName("읽기는 읽기 전용, 상태 변경은 쓰기 트랜잭션으로 나눠 Inventory 호출 중에는 트랜잭션이 없다")
        void splitsTransactions() {
            givenOrder(requested());
            given(salesOrderStockWriter.ship(any())).willAnswer(invocation -> {
                // 읽기 트랜잭션은 이미 커밋됐고 쓰기 트랜잭션은 아직 시작 전
                then(transactionManager).should(times(1)).getTransaction(any());
                then(transactionManager).should(times(1)).commit(any());
                return null;
            });

            service.approve(ORDER_ID, request, HQ_MANAGER);

            then(transactionManager).should(times(2)).getTransaction(any());
            then(transactionManager).should(times(2)).commit(any());
            then(transactionManager).should().getTransaction(
                    argThat(TransactionDefinition::isReadOnly));
        }

        @Test
        @DisplayName("없는 발주는 404이고 Inventory를 부르지 않는다")
        void notFound() {
            given(salesOrderRepository.findWithLinesById(ORDER_ID)).willReturn(Optional.empty());

            assertErrorCode(() -> service.approve(ORDER_ID, request, HQ_MANAGER), SalesErrorCode.SALES_ORDER_NOT_FOUND);
            assertNoStockCall();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("ADMIN, HQ_MANAGER가 아니면 403이고 Inventory를 부르지 않는다")
        void deniesOtherRoles(String role) {
            givenOrder(requested());

            assertThatThrownBy(() -> service.approve(ORDER_ID, request, new SalesUser(20L, "사용자", role, 2L)))
                    .isInstanceOf(AccessDeniedException.class);
            assertNoStockCall();
        }

        @Test
        @DisplayName("요청 version이 다르면 409 VERSION_CONFLICT이고 Inventory를 부르지 않는다")
        void rejectsStaleVersion() {
            givenOrder(requested());

            assertErrorCode(() -> service.approve(ORDER_ID, new ApproveSalesOrderRequest(1L), HQ_MANAGER),
                    SalesErrorCode.VERSION_CONFLICT);
            assertNoStockCall();
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = {"APPROVED", "REJECTED", "CANCELED", "RECEIVED"})
        @DisplayName("요청 상태가 아니면 Inventory를 부르기 전에 409 INVALID_STATUS")
        void rejectsInvalidStatus(SalesOrderStatus status) {
            givenOrder(inStatus(status));

            assertErrorCode(() -> service.approve(ORDER_ID, request, HQ_MANAGER), SalesErrorCode.INVALID_STATUS);
            assertNoStockCall();
        }

        @Test
        @DisplayName("재고 부족이면 409 INSUFFICIENT_STOCK을 그대로 올리고 발주는 다시 읽지도 바꾸지도 않는다")
        void keepsOrderWhenStockInsufficient() {
            SalesOrder order = givenOrder(requested());
            InsufficientStockException insufficient = new InsufficientStockException(
                    List.of(new FieldErrorResponse("lines[1].quantity", "현재고 2, 요청 3")));
            given(salesOrderStockWriter.ship(any())).willThrow(insufficient);

            assertThatThrownBy(() -> service.approve(ORDER_ID, request, HQ_MANAGER)).isSameAs(insufficient);
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
            then(salesOrderRepository).should(times(1)).findWithLinesById(ORDER_ID);
        }

        @Test
        @DisplayName("Inventory 실패(503)면 발주는 그대로")
        void keepsOrderWhenInventoryUnavailable() {
            SalesOrder order = givenOrder(requested());
            given(salesOrderStockWriter.ship(any()))
                    .willThrow(new SalesException(SalesErrorCode.STOCK_SERVICE_UNAVAILABLE));

            assertErrorCode(() -> service.approve(ORDER_ID, request, HQ_MANAGER),
                    SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        }

        @Test
        @DisplayName("Inventory 호출 중 다른 사용자가 발주를 바꿨으면(version 증가) 409 VERSION_CONFLICT이고 상태를 바꾸지 않는다")
        void rejectsChangeDuringInventoryCall() {
            SalesOrder changed = withState(inStatus(SalesOrderStatus.CANCELED), 1L);
            given(salesOrderRepository.findWithLinesById(ORDER_ID))
                    .willReturn(Optional.of(withState(requested(), 0L)))
                    .willReturn(Optional.of(changed));

            assertErrorCode(() -> service.approve(ORDER_ID, request, HQ_MANAGER), SalesErrorCode.VERSION_CONFLICT);
            then(salesOrderStockWriter).should().ship(any());
            assertThat(changed.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
            then(transactionManager).should().rollback(any());
        }
    }

    @Nested
    @DisplayName("도착 확인 (SO-08)")
    class Receive {

        private static ReceiveSalesOrderRequest request(LocalDate arrivalDate) {
            return new ReceiveSalesOrderRequest(0L, arrivalDate, "포장 일부 파손");
        }

        // 승인 상태 발주. 승인으로 version이 올라간 상태를 version 0으로 둔다.
        private SalesOrder givenApproved() {
            return givenOrder(inStatus(SalesOrderStatus.APPROVED));
        }

        @Test
        @DisplayName("지점 창고 재고를 반영한 뒤 RECEIVED로 바꾸고 도착일, 메모, 확인자, 이력을 남긴다")
        void receives() {
            SalesOrder order = givenApproved();

            SalesOrderSummary summary = service.receive(ORDER_ID, request(TODAY), REQUESTER);

            then(salesOrderStockWriter).should().receive(
                    new SalesOrderStockRequest(ORDER_ID, "SO-2026-0001", 2L, 20L, "포장 일부 파손", LINES));
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
            assertThat(order.getArrivalDate()).isEqualTo(TODAY);
            assertThat(order.getArrivalMemo()).isEqualTo("포장 일부 파손");
            assertThat(order.getReceivedByUserId()).isEqualTo(20L);
            assertThat(order.getReceivedAt()).isEqualTo(NOW);
            assertThat(order.getHistories().getLast().getAction()).isEqualTo(SalesOrderAction.RECEIVE);
            assertThat(summary.status()).isEqualTo(SalesOrderStatus.RECEIVED);
        }

        @Test
        @DisplayName("도착일은 서울 기준 승인일과 오늘(UTC로는 어제)까지 허용한다")
        void allowsArrivalDateBoundaries() {
            for (LocalDate arrivalDate : List.of(APPROVED_DATE, TODAY)) {
                givenApproved();

                assertThat(service.receive(ORDER_ID, request(arrivalDate), REQUESTER).status())
                        .isEqualTo(SalesOrderStatus.RECEIVED);
            }
        }

        @Test
        @DisplayName("도착일이 승인일 전이거나 서울 기준 내일이면 400 INVALID_ARRIVAL_DATE이고 Inventory를 부르지 않는다")
        void rejectsArrivalDateOutOfRange() {
            for (LocalDate arrivalDate : List.of(APPROVED_DATE.minusDays(1), TODAY.plusDays(1))) {
                givenApproved();

                assertErrorCode(() -> service.receive(ORDER_ID, request(arrivalDate), REQUESTER),
                        SalesErrorCode.ARRIVAL_DATE_OUT_OF_RANGE);
            }
            assertNoStockCall();
            assertThat(SalesErrorCode.ARRIVAL_DATE_OUT_OF_RANGE.getCode()).isEqualTo("INVALID_ARRIVAL_DATE");
        }

        @Test
        @DisplayName("다른 지점 발주는 404, 본사 역할은 403이고 Inventory를 부르지 않는다")
        void hidesOrDenies() {
            givenApproved();

            assertErrorCode(() -> service.receive(ORDER_ID, request(TODAY), JAMSIL_MANAGER),
                    SalesErrorCode.SALES_ORDER_NOT_FOUND);
            assertThatThrownBy(() -> service.receive(ORDER_ID, request(TODAY), HQ_MANAGER))
                    .isInstanceOf(AccessDeniedException.class);
            assertNoStockCall();
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = {"REQUESTED", "REJECTED", "CANCELED", "RECEIVED"})
        @DisplayName("승인 상태가 아니면 도착일 검사와 Inventory 호출 전에 409 INVALID_STATUS")
        void rejectsInvalidStatus(SalesOrderStatus status) {
            givenOrder(inStatus(status));

            assertErrorCode(() -> service.receive(ORDER_ID, request(TODAY.plusDays(5)), REQUESTER),
                    SalesErrorCode.INVALID_STATUS);
            assertNoStockCall();
        }

        @Test
        @DisplayName("Inventory 호출 중 version이 바뀌면 409 VERSION_CONFLICT")
        void rejectsChangeDuringInventoryCall() {
            given(salesOrderRepository.findWithLinesById(ORDER_ID))
                    .willReturn(Optional.of(withState(inStatus(SalesOrderStatus.APPROVED), 0L)))
                    .willReturn(Optional.of(withState(inStatus(SalesOrderStatus.APPROVED), 1L)));

            assertErrorCode(() -> service.receive(ORDER_ID, request(TODAY), REQUESTER), SalesErrorCode.VERSION_CONFLICT);
            then(salesOrderStockWriter).should().receive(any());
            then(salesOrderStockWriter).should(never()).ship(any());
        }
    }
}
