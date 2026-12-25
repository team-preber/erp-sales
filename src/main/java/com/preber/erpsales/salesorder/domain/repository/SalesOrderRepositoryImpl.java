package com.preber.erpsales.salesorder.domain.repository;

import static com.preber.erpsales.salesorder.domain.QSalesOrder.salesOrder;
import static com.preber.erpsales.salesorder.domain.QSalesOrderHistory.salesOrderHistory;
import static com.preber.erpsales.salesorder.domain.QSalesOrderLine.salesOrderLine;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.JPQLSubQuery;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

/**
 * 발주 목록 쿼리
 * 목록은 한 페이지의 발주 ID를 먼저 고른 뒤, 그 발주의 라인만 조인해 품목 수와 총 수량을 집계한다 (N+1 없음).
 * 한 쿼리로 묶어 집계하면 페이지를 자르기 전에 조건에 맞는 발주의 라인을 모두 읽는다.
 * 개수는 라인 조인 없이 발주만 센다.
 */
@RequiredArgsConstructor
public class SalesOrderRepositoryImpl implements SalesOrderRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public Page<SalesOrderListRow> search(
            SalesOrderSearchCondition condition, SortSpec<SalesOrderSortField> sort, Pageable pageable) {
        BooleanExpression[] where = conditionsOf(condition);
        OrderSpecifier<?>[] order = orderOf(sort);

        List<Long> pageIds = queryFactory
                .select(salesOrder.id)
                .from(salesOrder)
                .where(where)
                .orderBy(order)
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> countQuery = queryFactory
                .select(salesOrder.count())
                .from(salesOrder)
                .where(where);

        return PageableExecutionUtils.getPage(rowsOf(pageIds, order), pageable, countQuery::fetchOne);
    }

    private List<SalesOrderListRow> rowsOf(List<Long> salesOrderIds, OrderSpecifier<?>[] order) {
        if (salesOrderIds.isEmpty()) {
            return List.of();
        }
        // group by 발주 id: PostgreSQL은 PK로 묶으면 같은 행의 다른 컬럼도 select, order by에 쓸 수 있다.
        return queryFactory
                .select(Projections.constructor(SalesOrderListRow.class,
                        salesOrder.id,
                        salesOrder.orderNumber,
                        salesOrder.status,
                        salesOrder.urgency,
                        salesOrder.branchWarehouseId,
                        salesOrder.branchWarehouseName,
                        salesOrder.requestedByUserId,
                        salesOrder.requestedByName,
                        salesOrder.requestedAt,
                        salesOrder.desiredArrivalDate,
                        salesOrderLine.count(),
                        salesOrderLine.quantity.sumLong()))
                .from(salesOrder)
                .join(salesOrder.lines, salesOrderLine)
                .where(salesOrder.id.in(salesOrderIds))
                .groupBy(salesOrder.id)
                .orderBy(order)
                .fetch();
    }

    /**
     * 조건부 합계(sum(case when ...))로 모든 카운트를 쿼리 1번에 계산한다.
     * 집계에 쓰는 발주(도착 전이거나 최근에 도착 완료)만 읽어, 오래된 완료 발주가 쌓여도 읽는 양이 늘지 않게 한다.
     * 반려, 취소에는 시각 컬럼이 없어서 REJECT, CANCEL 이력의 기록 시각(created_at)으로 최근 기간을 판단한다.
     * 반려와 취소는 종료 상태라 발주마다 이력이 하나뿐이므로, 발주마다 이력을 찾지 않고 최근 이력을 바로 센다.
     */
    @Override
    public SalesOrderOverviewCounts overview(Long branchWarehouseId, LocalDate today, Instant recentFrom, Instant now) {
        // 처리 중인 발주는 아직 끝나지 않았으므로 처리 전 상태와 함께 센다.
        BooleanExpression requested = salesOrder.status.in(SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVING);
        BooleanExpression approved = salesOrder.status.in(SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVING);
        BooleanExpression overdue = overdueAsOf(today);
        BooleanExpression receivedRecently = salesOrder.status.eq(SalesOrderStatus.RECEIVED)
                .and(salesOrder.receivedAt.between(recentFrom, now));

        return queryFactory
                .select(Projections.constructor(SalesOrderOverviewCounts.class,
                        countWhen(requested),
                        countWhen(requested.and(salesOrder.urgency.eq(Urgency.URGENT))),
                        countWhen(approved),
                        countWhen(approved.and(overdue)),
                        countWhen(overdue),
                        countWhen(receivedRecently),
                        closedCount(branchWarehouseId, recentFrom, now)))
                .from(salesOrder)
                .where(branchWarehouseIdEq(branchWarehouseId),
                        salesOrder.status.in(SalesOrderStatus.awaitingArrival()).or(receivedRecently))
                .fetchOne();
    }

    private static JPQLSubQuery<Long> closedCount(Long branchWarehouseId, Instant recentFrom, Instant now) {
        return JPAExpressions
                .select(salesOrderHistory.count())
                .from(salesOrderHistory)
                .where(salesOrderHistory.action.in(SalesOrderAction.REJECT, SalesOrderAction.CANCEL),
                        salesOrderHistory.createdAt.between(recentFrom, now),
                        branchWarehouseId == null
                                ? null : salesOrderHistory.salesOrder.branchWarehouseId.eq(branchWarehouseId));
    }

    private static NumberExpression<Long> countWhen(BooleanExpression condition) {
        return new CaseBuilder().when(condition).then(1L).otherwise(0L).sumLong();
    }

    private BooleanExpression[] conditionsOf(SalesOrderSearchCondition condition) {
        return new BooleanExpression[] {
                keywordContains(condition.keyword()),
                branchWarehouseIdEq(condition.branchWarehouseId()),
                statusIn(condition.statuses()),
                requestedAtGoe(condition.requestedFrom()),
                requestedAtLt(condition.requestedTo()),
                overdueAsOf(condition.overdueAsOf())
        };
    }

    // containsIgnoreCase는 LIKE 특수문자(%, _)를 이스케이프하므로 입력 글자 그대로 찾는다.
    private BooleanExpression keywordContains(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String value = keyword.strip();
        return salesOrder.orderNumber.containsIgnoreCase(value)
                .or(salesOrder.requestedByName.containsIgnoreCase(value));
    }

    private BooleanExpression branchWarehouseIdEq(Long branchWarehouseId) {
        return branchWarehouseId == null ? null : salesOrder.branchWarehouseId.eq(branchWarehouseId);
    }

    private BooleanExpression statusIn(Set<SalesOrderStatus> statuses) {
        return statuses == null || statuses.isEmpty() ? null : salesOrder.status.in(statuses);
    }

    private BooleanExpression requestedAtGoe(Instant from) {
        return from == null ? null : salesOrder.requestedAt.goe(from);
    }

    private BooleanExpression requestedAtLt(Instant to) {
        return to == null ? null : salesOrder.requestedAt.lt(to);
    }

    private BooleanExpression overdueAsOf(LocalDate today) {
        if (today == null) {
            return null;
        }
        return salesOrder.status.in(SalesOrderStatus.awaitingArrival())
                .and(salesOrder.desiredArrivalDate.lt(today));
    }

    // 같은 값끼리는 최근 요청 순, 그다음 id로 순서를 고정해 페이지마다 순서가 바뀌지 않게 한다.
    // 긴급도는 문자열 순서에 기대지 않도록 URGENT를 1, NORMAL을 0으로 바꿔 정렬한다.
    private OrderSpecifier<?>[] orderOf(SortSpec<SalesOrderSortField> sort) {
        Order order = sort.isAscending() ? Order.ASC : Order.DESC;
        ComparableExpressionBase<?> key = switch (sort.field()) {
            case REQUESTED_AT -> salesOrder.requestedAt;
            case DESIRED_ARRIVAL_DATE -> salesOrder.desiredArrivalDate;
            case URGENCY -> new CaseBuilder()
                    .when(salesOrder.urgency.eq(Urgency.URGENT)).then(1)
                    .otherwise(0);
        };
        return new OrderSpecifier<?>[] {
                new OrderSpecifier<>(order, key),
                new OrderSpecifier<>(Order.DESC, salesOrder.requestedAt),
                new OrderSpecifier<>(Order.DESC, salesOrder.id)
        };
    }
}
