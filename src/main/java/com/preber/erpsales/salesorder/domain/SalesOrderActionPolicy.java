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
 */
public final class SalesOrderActionPolicy {

    private static final String ADMIN = "ADMIN";
    private static final String HQ_MANAGER = "HQ_MANAGER";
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

    public static boolean can(SalesOrderAction action, Target target, SalesUser user) {
        return switch (action) {
            case APPROVE, REJECT -> target.status() == SalesOrderStatus.REQUESTED && isHqApprover(user);
            case CANCEL -> target.status() == SalesOrderStatus.REQUESTED && canCancel(target, user);
            case RECEIVE -> target.status() == SalesOrderStatus.APPROVED && isBranchUser(user) && sameBranch(target, user);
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
