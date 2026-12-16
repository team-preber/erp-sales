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
 * 목록, 상세 응답과 상태 변경 API의 권한 검사에서 같은 규칙을 쓴다.
 */
public final class SalesOrderActionPolicy {

    private static final String ADMIN = "ADMIN";
    private static final String HQ_MANAGER = "HQ_MANAGER";
    private static final String BRANCH_MANAGER = "BRANCH_MANAGER";
    private static final String BRANCH_STAFF = "BRANCH_STAFF";

    private SalesOrderActionPolicy() {
    }

    public static Set<SalesOrderAction> availableActions(SalesOrder order, SalesUser user) {
        Set<SalesOrderAction> actions = EnumSet.noneOf(SalesOrderAction.class);
        for (SalesOrderAction action : EnumSet.of(
                SalesOrderAction.APPROVE, SalesOrderAction.REJECT, SalesOrderAction.CANCEL, SalesOrderAction.RECEIVE)) {
            if (can(action, order, user)) {
                actions.add(action);
            }
        }
        return actions;
    }

    public static boolean can(SalesOrderAction action, SalesOrder order, SalesUser user) {
        return switch (action) {
            case APPROVE, REJECT -> order.getStatus() == SalesOrderStatus.REQUESTED && isHqApprover(user);
            case CANCEL -> order.getStatus() == SalesOrderStatus.REQUESTED && canCancel(order, user);
            case RECEIVE -> order.getStatus() == SalesOrderStatus.APPROVED && isBranchUser(user) && sameBranch(order, user);
            case REQUEST -> false;
        };
    }

    private static boolean isHqApprover(SalesUser user) {
        return user.hasRole(ADMIN) || user.hasRole(HQ_MANAGER);
    }

    private static boolean isBranchUser(SalesUser user) {
        return user.hasRole(BRANCH_MANAGER) || user.hasRole(BRANCH_STAFF);
    }

    private static boolean canCancel(SalesOrder order, SalesUser user) {
        if (isHqApprover(user)) {
            return true;
        }
        if (user.hasRole(BRANCH_MANAGER)) {
            return sameBranch(order, user);
        }
        if (user.hasRole(BRANCH_STAFF)) {
            return sameBranch(order, user) && Objects.equals(order.getRequestedByUserId(), user.userId());
        }
        return false;
    }

    private static boolean sameBranch(SalesOrder order, SalesUser user) {
        return user.warehouseId() != null && Objects.equals(order.getBranchWarehouseId(), user.warehouseId());
    }
}
