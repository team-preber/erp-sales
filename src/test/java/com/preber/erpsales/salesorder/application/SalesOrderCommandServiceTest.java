package com.preber.erpsales.salesorder.application;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.CancelSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.RejectSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.CancelReason;
import com.preber.erpsales.salesorder.domain.RejectReason;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderHistory;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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

/**
 * 픽스처 발주: 강남(지점 창고 2), 요청자 20(BRANCH_STAFF), version 0으로 둔다.
 */
@ExtendWith(MockitoExtension.class)
class SalesOrderCommandServiceTest {

    private static final Long ORDER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");
    private static final SalesUser HQ_MANAGER = new SalesUser(10L, "김본사", "HQ_MANAGER", null);
    private static final SalesUser ADMIN = new SalesUser(1L, "관리자", "ADMIN", null);
    private static final SalesUser HQ_STAFF = new SalesUser(11L, "정본사", "HQ_STAFF", null);
    private static final SalesUser REQUESTER = new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L);
    private static final SalesUser OTHER_STAFF = new SalesUser(22L, "다른직원", "BRANCH_STAFF", 2L);
    private static final SalesUser GANGNAM_MANAGER = new SalesUser(21L, "박지점", "BRANCH_MANAGER", 2L);
    private static final SalesUser JAMSIL_MANAGER = new SalesUser(31L, "최잠실", "BRANCH_MANAGER", 3L);

    @Mock
    private SalesOrderRepository salesOrderRepository;

    private SalesOrderCommandService service;

    @BeforeEach
    void setUp() {
        service = new SalesOrderCommandService(salesOrderRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private SalesOrder givenOrder(SalesOrder order) {
        ReflectionTestUtils.setField(order, "version", 0L);
        given(salesOrderRepository.findWithLinesById(ORDER_ID)).willReturn(Optional.of(order));
        return order;
    }

    private static RejectSalesOrderRequest reject(Long version) {
        return new RejectSalesOrderRequest(version, RejectReason.OUT_OF_STOCK, "출고 창고 재고 부족");
    }

    private static CancelSalesOrderRequest cancel(Long version) {
        return new CancelSalesOrderRequest(version, CancelReason.BRANCH_WITHDRAWN, null);
    }

    private static void assertErrorCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode().getCode())
                .isEqualTo(code);
    }

    @Nested
    @DisplayName("반려 (SO-06)")
    class Reject {

        @Test
        @DisplayName("REQUESTED 발주를 반려하면 REJECTED가 되고 사유 코드, 메모, 실행자, 시각이 이력에 남는다")
        void rejects() {
            SalesOrder order = givenOrder(requested());

            SalesOrderSummary summary = service.reject(ORDER_ID, reject(0L), HQ_MANAGER);

            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.REJECTED);
            SalesOrderHistory history = order.getHistories().getLast();
            assertThat(history.getAction()).isEqualTo(SalesOrderAction.REJECT);
            assertThat(history.getPreviousStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
            assertThat(history.getReasonCode()).isEqualTo("OUT_OF_STOCK");
            assertThat(history.getMemo()).isEqualTo("출고 창고 재고 부족");
            assertThat(history.getActorUserId()).isEqualTo(10L);
            assertThat(history.getActorName()).isEqualTo("김본사");
            assertThat(history.getActorRole()).isEqualTo("HQ_MANAGER");
            assertThat(history.getCreatedAt()).isEqualTo(NOW);
            assertThat(summary.status()).isEqualTo(SalesOrderStatus.REJECTED);
            assertThat(summary.availableActions()).isEmpty();
        }

        @Test
        @DisplayName("ADMIN도 반려할 수 있다")
        void adminRejects() {
            givenOrder(requested());

            assertThat(service.reject(ORDER_ID, reject(0L), ADMIN).status()).isEqualTo(SalesOrderStatus.REJECTED);
        }

        @Test
        @DisplayName("사유가 OTHER인데 메모가 없으면 발주를 읽기 전에 400 MEMO_REQUIRED")
        void requiresMemoForOther() {
            assertErrorCode(() -> service.reject(ORDER_ID,
                    new RejectSalesOrderRequest(0L, RejectReason.OTHER, " "), HQ_MANAGER), "MEMO_REQUIRED");
            then(salesOrderRepository).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("없는 발주는 404 SALES_ORDER_NOT_FOUND")
        void notFound() {
            given(salesOrderRepository.findWithLinesById(ORDER_ID)).willReturn(Optional.empty());

            assertErrorCode(() -> service.reject(ORDER_ID, reject(0L), HQ_MANAGER), "SALES_ORDER_NOT_FOUND");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("ADMIN, HQ_MANAGER가 아니면 403 (같은 지점 사용자도)")
        void deniesOtherRoles(String role) {
            givenOrder(requested());

            assertThatThrownBy(() -> service.reject(ORDER_ID, reject(0L), new SalesUser(20L, "사용자", role, 2L)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("요청 version이 다르면 409 VERSION_CONFLICT이고 상태는 그대로")
        void rejectsStaleVersion() {
            SalesOrder order = givenOrder(requested());

            assertErrorCode(() -> service.reject(ORDER_ID, reject(1L), HQ_MANAGER), "VERSION_CONFLICT");
            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = {"APPROVED", "REJECTED", "CANCELED", "RECEIVED"})
        @DisplayName("요청 상태가 아니면 403이 아니라 409 INVALID_STATUS")
        void rejectsInvalidStatus(SalesOrderStatus status) {
            givenOrder(inStatus(status));

            assertErrorCode(() -> service.reject(ORDER_ID, reject(0L), HQ_MANAGER), "INVALID_STATUS");
        }
    }

    @Nested
    @DisplayName("취소 (SO-07)")
    class Cancel {

        @Test
        @DisplayName("본인이 요청한 발주를 BRANCH_STAFF가 취소하면 CANCELED가 되고 이력이 남는다")
        void requesterCancels() {
            SalesOrder order = givenOrder(requested());

            SalesOrderSummary summary = service.cancel(ORDER_ID,
                    new CancelSalesOrderRequest(0L, CancelReason.OTHER, "다른 경로로 조달"), REQUESTER);

            assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
            SalesOrderHistory history = order.getHistories().getLast();
            assertThat(history.getAction()).isEqualTo(SalesOrderAction.CANCEL);
            assertThat(history.getReasonCode()).isEqualTo("OTHER");
            assertThat(history.getMemo()).isEqualTo("다른 경로로 조달");
            assertThat(history.getActorUserId()).isEqualTo(20L);
            assertThat(history.getCreatedAt()).isEqualTo(NOW);
            assertThat(summary.status()).isEqualTo(SalesOrderStatus.CANCELED);
            assertThat(summary.availableActions()).isEmpty();
        }

        @Test
        @DisplayName("같은 지점 BRANCH_MANAGER, ADMIN, HQ_MANAGER는 다른 사람이 요청한 발주도 취소한다")
        void managersCancel() {
            for (SalesUser user : new SalesUser[] {GANGNAM_MANAGER, ADMIN, HQ_MANAGER}) {
                SalesOrder order = givenOrder(requested());

                service.cancel(ORDER_ID, cancel(0L), user);

                assertThat(order.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
            }
        }

        @Test
        @DisplayName("같은 지점이라도 BRANCH_STAFF가 다른 사람이 요청한 발주를 취소하면 403")
        void deniesOtherStaff() {
            givenOrder(requested());

            assertThatThrownBy(() -> service.cancel(ORDER_ID, cancel(0L), OTHER_STAFF))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("HQ_STAFF는 403")
        void deniesHqStaff() {
            givenOrder(requested());

            assertThatThrownBy(() -> service.cancel(ORDER_ID, cancel(0L), HQ_STAFF))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("다른 지점 발주는 403이 아니라 없는 발주와 같은 404")
        void hidesOtherBranch() {
            givenOrder(requested());

            assertErrorCode(() -> service.cancel(ORDER_ID, cancel(0L), JAMSIL_MANAGER), "SALES_ORDER_NOT_FOUND");
        }

        @Test
        @DisplayName("권한 검사가 버전 검사보다 먼저: 권한 없는 사용자는 version이 틀려도 403")
        void checksPermissionBeforeVersion() {
            givenOrder(requested());

            assertThatThrownBy(() -> service.cancel(ORDER_ID, cancel(5L), OTHER_STAFF))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("버전 검사가 상태 검사보다 먼저: 이미 승인된 발주라도 version이 다르면 409 VERSION_CONFLICT")
        void checksVersionBeforeStatus() {
            givenOrder(inStatus(SalesOrderStatus.APPROVED));

            assertErrorCode(() -> service.cancel(ORDER_ID, cancel(1L), REQUESTER), "VERSION_CONFLICT");
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = SalesOrderStatus.class, names = {"APPROVED", "REJECTED", "CANCELED", "RECEIVED"})
        @DisplayName("본인 요청이라도 요청 상태가 아니면 403이 아니라 409 INVALID_STATUS")
        void rejectsInvalidStatus(SalesOrderStatus status) {
            givenOrder(inStatus(status));

            assertErrorCode(() -> service.cancel(ORDER_ID, cancel(0L), REQUESTER), "INVALID_STATUS");
        }

        @Test
        @DisplayName("사유가 OTHER인데 메모가 없으면 400 MEMO_REQUIRED")
        void requiresMemoForOther() {
            assertErrorCode(() -> service.cancel(ORDER_ID,
                    new CancelSalesOrderRequest(0L, CancelReason.OTHER, null), REQUESTER), "MEMO_REQUIRED");
            then(salesOrderRepository).shouldHaveNoInteractions();
        }
    }
}
