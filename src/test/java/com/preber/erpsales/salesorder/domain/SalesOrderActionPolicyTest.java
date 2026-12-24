package com.preber.erpsales.salesorder.domain;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.global.security.SalesUser;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * availableActions 규칙 표 전체 검증
 * 픽스처 발주: 지점 창고 2, 요청자 20 (BRANCH_STAFF)
 * 사용자: 같은 지점 창고 2, 다른 지점 창고 3, 본사는 창고 없음
 */
class SalesOrderActionPolicyTest {

    private static Set<SalesOrderAction> actions(String value) {
        if (value == null || value.isBlank()) {
            return EnumSet.noneOf(SalesOrderAction.class);
        }
        return Arrays.stream(value.split(" ")).map(SalesOrderAction::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(SalesOrderAction.class)));
    }

    private static Long warehouse(String value) {
        return value == null || value.isBlank() ? null : Long.valueOf(value);
    }

    @ParameterizedTest(name = "{0} 발주, {1}(사용자 {2}, 창고 {3}) -> [{4}]")
    @CsvSource(delimiter = '|', value = {
            // REQUESTED
            "REQUESTED | ADMIN          | 1  |   | APPROVE REJECT CANCEL",
            "REQUESTED | HQ_MANAGER     | 10 |   | APPROVE REJECT CANCEL",
            "REQUESTED | HQ_STAFF       | 11 |   | ",
            "REQUESTED | BRANCH_MANAGER | 21 | 2 | CANCEL",
            "REQUESTED | BRANCH_MANAGER | 31 | 3 | ",
            "REQUESTED | BRANCH_STAFF   | 20 | 2 | CANCEL",
            "REQUESTED | BRANCH_STAFF   | 22 | 2 | ",
            "REQUESTED | BRANCH_STAFF   | 20 | 3 | ",
            // APPROVING: 재고 반영 결과를 기다리는 동안 아무 동작도 할 수 없다
            "APPROVING | ADMIN          | 1  |   | ",
            "APPROVING | HQ_MANAGER     | 10 |   | ",
            "APPROVING | BRANCH_MANAGER | 21 | 2 | ",
            "APPROVING | BRANCH_STAFF   | 20 | 2 | ",
            // APPROVED
            "APPROVED  | ADMIN          | 1  |   | ",
            "APPROVED  | HQ_MANAGER     | 10 |   | ",
            "APPROVED  | HQ_STAFF       | 11 |   | ",
            "APPROVED  | BRANCH_MANAGER | 21 | 2 | RECEIVE",
            "APPROVED  | BRANCH_MANAGER | 31 | 3 | ",
            "APPROVED  | BRANCH_STAFF   | 22 | 2 | RECEIVE",
            "APPROVED  | BRANCH_STAFF   | 20 | 3 | ",
            // RECEIVING
            "RECEIVING | HQ_MANAGER     | 10 |   | ",
            "RECEIVING | BRANCH_MANAGER | 21 | 2 | ",
            "RECEIVING | BRANCH_STAFF   | 22 | 2 | ",
            // 종료 상태
            "REJECTED  | ADMIN          | 1  |   | ",
            "REJECTED  | BRANCH_MANAGER | 21 | 2 | ",
            "CANCELED  | HQ_MANAGER     | 10 |   | ",
            "CANCELED  | BRANCH_STAFF   | 20 | 2 | ",
            "RECEIVED  | ADMIN          | 1  |   | ",
            "RECEIVED  | BRANCH_MANAGER | 21 | 2 | ",
    })
    void availableActions(SalesOrderStatus status, String role, Long userId, String warehouseId, String expected) {
        SalesOrder order = inStatus(status);
        SalesUser user = new SalesUser(userId, "사용자", role, warehouse(warehouseId));

        assertThat(SalesOrderActionPolicy.availableActions(order, user)).isEqualTo(actions(expected));
        for (SalesOrderAction action : actions(expected)) {
            assertThat(SalesOrderActionPolicy.can(action, order, user)).isTrue();
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "REQUESTED | BRANCH_STAFF | 20 | 2 | CANCEL",
            "APPROVED  | BRANCH_STAFF | 22 | 2 | RECEIVE",
            "REQUESTED | HQ_MANAGER   | 10 |   | APPROVE REJECT CANCEL",
    })
    @DisplayName("엔티티 없이 상태, 지점, 요청자(Target)만으로도 같은 결과")
    void sameResultWithTarget(SalesOrderStatus status, String role, Long userId, String warehouseId, String expected) {
        SalesOrder order = inStatus(status);
        SalesUser user = new SalesUser(userId, "사용자", role, warehouse(warehouseId));
        SalesOrderActionPolicy.Target target = new SalesOrderActionPolicy.Target(
                order.getStatus(), order.getBranchWarehouseId(), order.getRequestedByUserId());

        assertThat(SalesOrderActionPolicy.availableActions(target, user))
                .isEqualTo(actions(expected))
                .isEqualTo(SalesOrderActionPolicy.availableActions(order, user));
    }

    @ParameterizedTest(name = "{0}(창고 {1}) -> {2}")
    @CsvSource(delimiter = '|', value = {
            "ADMIN          |   | true",
            "HQ_MANAGER     |   | true",
            "HQ_STAFF       |   | true",
            "BRANCH_MANAGER | 2 | true",
            "BRANCH_STAFF   | 2 | true",
            "BRANCH_MANAGER | 3 | false",
            "BRANCH_STAFF   | 3 | false",
            "BRANCH_STAFF   |   | false",
            "UNKNOWN        | 2 | false",
    })
    @DisplayName("본사 역할은 모든 발주를, 지점 역할은 같은 지점 발주만 볼 수 있다")
    void canView(String role, String warehouseId, boolean expected) {
        SalesUser user = new SalesUser(99L, "사용자", role, warehouse(warehouseId));

        assertThat(SalesOrderActionPolicy.canView(inStatus(SalesOrderStatus.RECEIVED), user)).isEqualTo(expected);
    }

    /**
     * 상태와 무관한 역할, 소유 조건 (상태 변경 API의 403 판단)
     * 픽스처 발주: 지점 창고 2, 요청자 20. 종료 상태(RECEIVED) 발주로 판단해도 결과가 같아야 한다.
     */
    @ParameterizedTest(name = "{0}, {1}(사용자 {2}, 창고 {3}) -> {4}")
    @CsvSource(delimiter = '|', value = {
            "APPROVE | ADMIN          | 1  |   | true",
            "APPROVE | HQ_MANAGER     | 10 |   | true",
            "APPROVE | HQ_STAFF       | 11 |   | false",
            "APPROVE | BRANCH_MANAGER | 21 | 2 | false",
            "REJECT  | ADMIN          | 1  |   | true",
            "REJECT  | HQ_MANAGER     | 10 |   | true",
            "REJECT  | HQ_STAFF       | 11 |   | false",
            "REJECT  | BRANCH_MANAGER | 21 | 2 | false",
            "REJECT  | BRANCH_STAFF   | 20 | 2 | false",
            "CANCEL  | ADMIN          | 1  |   | true",
            "CANCEL  | HQ_MANAGER     | 10 |   | true",
            "CANCEL  | HQ_STAFF       | 11 |   | false",
            "CANCEL  | BRANCH_MANAGER | 21 | 2 | true",
            "CANCEL  | BRANCH_MANAGER | 31 | 3 | false",
            "CANCEL  | BRANCH_STAFF   | 20 | 2 | true",
            "CANCEL  | BRANCH_STAFF   | 22 | 2 | false",
            "CANCEL  | BRANCH_STAFF   | 20 | 3 | false",
            "RECEIVE | ADMIN          | 1  |   | false",
            "RECEIVE | HQ_MANAGER     | 10 |   | false",
            "RECEIVE | BRANCH_MANAGER | 21 | 2 | true",
            "RECEIVE | BRANCH_STAFF   | 22 | 2 | true",
            "RECEIVE | BRANCH_STAFF   | 20 | 3 | false",
            "REQUEST | ADMIN          | 1  |   | false",
    })
    @DisplayName("isPermitted는 상태를 보지 않고 역할과 소유 조건만 본다")
    void isPermitted(SalesOrderAction action, String role, Long userId, String warehouseId, boolean expected) {
        SalesUser user = new SalesUser(userId, "사용자", role, warehouse(warehouseId));

        for (SalesOrderStatus status : SalesOrderStatus.values()) {
            assertThat(SalesOrderActionPolicy.isPermitted(action, inStatus(status), user))
                    .as("%s 상태", status)
                    .isEqualTo(expected);
        }
    }
}
