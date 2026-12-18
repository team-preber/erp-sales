package com.preber.erpsales.salesorder.domain;

import com.preber.erpsales.global.security.SalesUser;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * 사용자가 발주에 지금 할 수 있는 동작 (명세 availableActions)
 * - APPROVE, REJECT: REQUESTED, ADMIN 또는 HQ_MANAGER
 * - CANCEL: REQUESTED, ADMIN, HQ_MANAGER, 같은 지점의 BRANCH_MANAGER, 본인이 요청한 BRANCH_STAFF
 * - RECEIVE: APPROVED, 같은 지점의 BRANCH_MANAGER 또는 BRANCH_STAFF
 * 판단에는 상태, 요청 지점 창고, 요청자만 쓴다. 엔티티 없이 목록 조회 결과로도 판단할 수 있게 Target으로 받는다.
 * 목록, 상세 응답과 상태 변경 API의 권한 검사에서 같은 규칙을 쓴다.
 *
 * 볼 수 있는 발주 (canView): 본사 역할(ADMIN, HQ_MANAGER, HQ_STAFF)은 전부, 지점 역할은 같은 지점 발주만
 * 볼 수 없는 발주는 상세와 상태 변경에서 없는 발주와 같은 404로 응답해 존재 여부를 숨긴다.
 */
public final class SalesOrderActionPolicy {

    private static final String ADMIN = "ADMIN";
    private static final String HQ_MANAGER = "HQ_MANAGER";
    private static final String HQ_STAFF = "HQ_STAFF";
    private static final String BRANCH_MANAGER = "BRANCH_MANAGER";
    private static final String BRANCH_STAFF = "BRANCH_STAFF";
    private static final Set<SalesOrderAction> DECISIONS = EnumSet.of(
            SalesOrderAction.APPROVE, SalesOrderAction.REJECT, SalesOrderAction.CANCEL, SalesOrderAction.RECEIVE);

    private SalesOrderActionPolicy() {
    }

    /**
     * 정책 판단에 필요한 발주 정보
     */
    public record Target(SalesOrderStatus status, Long branchWarehouseId, Long requestedByUserId) {

        public static Target of(SalesOrder order) {
            return new Target(order.getStatus(), order.getBranchWarehouseId(), order.getRequestedByUserId());
        }
    }

    // 본사 역할은 모든 지점 발주를 본다. 그 외 역할은 소속 지점 범위로 제한한다.
    public static boolean seesAllBranches(SalesUser user) {
        return user.hasRole(ADMIN) || user.hasRole(HQ_MANAGER) || user.hasRole(HQ_STAFF);
    }

    public static boolean canView(SalesOrder order, SalesUser user) {
        return canView(Target.of(order), user);
    }

    public static boolean canView(Target target, SalesUser user) {
        if (seesAllBranches(user)) {
            return true;
        }
        return isBranchUser(user) && sameBranch(target, user);
    }

    public static Set<SalesOrderAction> availableActions(SalesOrder order, SalesUser user) {
        return availableActions(Target.of(order), user);
    }

    public static Set<SalesOrderAction> availableActions(Target target, SalesUser user) {
        Set<SalesOrderAction> actions = EnumSet.noneOf(SalesOrderAction.class);
        for (SalesOrderAction action : DECISIONS) {
            if (can(action, target, user)) {
                actions.add(action);
            }
        }
        return actions;
    }

    public static boolean can(SalesOrderAction action, SalesOrder order, SalesUser user) {
        return can(action, Target.of(order), user);
    }

    // 지금 할 수 있는 동작 = 상태 조건과 역할, 소유 조건(isPermitted)을 모두 만족
    public static boolean can(SalesOrderAction action, Target target, SalesUser user) {
        return statusAllows(action, target.status()) && isPermitted(action, target, user);
    }

    /**
     * 상태와 무관하게 역할과 소유 조건만 본다. 상태 변경 API의 403 판단에 쓴다.
     * 상태가 맞지 않는 것은 403이 아니라 도메인의 409 INVALID_STATUS로 응답해야 하므로 여기서 상태를 보지 않는다.
     */
    public static boolean isPermitted(SalesOrderAction action, Target target, SalesUser user) {
        return switch (action) {
            case APPROVE, REJECT -> isHqApprover(user);
            case CANCEL -> canCancel(target, user);
            case RECEIVE -> isBranchUser(user) && sameBranch(target, user);
            case REQUEST -> false;
        };
    }

    public static boolean isPermitted(SalesOrderAction action, SalesOrder order, SalesUser user) {
        return isPermitted(action, Target.of(order), user);
    }

    // 상태 조건만 본다. 재고 반영 전 상태 사전 확인(409 INVALID_STATUS)에 쓴다.
    public static boolean statusAllows(SalesOrderAction action, SalesOrderStatus status) {
        return switch (action) {
            case APPROVE, REJECT, CANCEL -> status == SalesOrderStatus.REQUESTED;
            case RECEIVE -> status == SalesOrderStatus.APPROVED;
            case REQUEST -> false;
        };
    }

    private static boolean isHqApprover(SalesUser user) {
        return user.hasRole(ADMIN) || user.hasRole(HQ_MANAGER);
    }

    private static boolean isBranchUser(SalesUser user) {
        return user.hasRole(BRANCH_MANAGER) || user.hasRole(BRANCH_STAFF);
    }

    private static boolean canCancel(Target target, SalesUser user) {
        if (isHqApprover(user)) {
            return true;
        }
        if (user.hasRole(BRANCH_MANAGER)) {
            return sameBranch(target, user);
        }
        if (user.hasRole(BRANCH_STAFF)) {
            return sameBranch(target, user) && Objects.equals(target.requestedByUserId(), user.userId());
        }
        return false;
    }

    private static boolean sameBranch(Target target, SalesUser user) {
        return user.warehouseId() != null && Objects.equals(target.branchWarehouseId(), user.warehouseId());
    }
}
