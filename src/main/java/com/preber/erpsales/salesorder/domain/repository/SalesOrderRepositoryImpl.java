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
 * 목록은 발주와 라인을 조인해 발주별로 묶고 품목 수와 총 수량을 집계해 한 번에 읽는다 (N+1 없음).
 * 개수는 라인 조인 없이 발주만 센다.
 */
@RequiredArgsConstructor
public class SalesOrderRepositoryImpl implements SalesOrderRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    @Override
    public Page<SalesOrderListRow> search(
            SalesOrderSearchCondition condition, SortSpec<SalesOrderSortField> sort, Pageable pageable) {
        BooleanExpression[] where = conditionsOf(condition);

        // group by 발주 id: PostgreSQL은 PK로 묶으면 같은 행의 다른 컬럼도 select, order by에 쓸 수 있다.
        List<SalesOrderListRow> content = queryFactory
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
                .where(where)
                .groupBy(salesOrder.id)
                .orderBy(orderOf(sort))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        JPAQuery<Long> countQuery = queryFactory
                .select(salesOrder.count())
                .from(salesOrder)
                .where(where);

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    /**
     * 조건부 합계(sum(case when ...))로 모든 카운트를 쿼리 1번에 계산한다.
     * 반려, 취소에는 시각 컬럼이 없어서 REJECT, CANCEL 이력의 기록 시각(created_at)으로 최근 기간을 판단한다.
     */
    @Override
    public SalesOrderOverviewCounts overview(Long branchWarehouseId, LocalDate today, Instant recentFrom, Instant now) {
        // 처리 중인 발주는 아직 끝나지 않았으므로 처리 전 상태와 함께 센다.
        BooleanExpression requested = salesOrder.status.in(SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVING);
        BooleanExpression approved = salesOrder.status.in(SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVING);
        BooleanExpression overdue = overdueAsOf(today);
        BooleanExpression receivedRecently = salesOrder.status.eq(SalesOrderStatus.RECEIVED)
                .and(salesOrder.receivedAt.between(recentFrom, now));
        BooleanExpression closedRecently = salesOrder.status.in(SalesOrderStatus.REJECTED, SalesOrderStatus.CANCELED)
                .and(JPAExpressions.selectOne()
                        .from(salesOrderHistory)
                        .where(salesOrderHistory.salesOrder.eq(salesOrder),
                                salesOrderHistory.action.in(SalesOrderAction.REJECT, SalesOrderAction.CANCEL),
                                salesOrderHistory.createdAt.between(recentFrom, now))
                        .exists());

        return queryFactory
                .select(Projections.constructor(SalesOrderOverviewCounts.class,
                        countWhen(requested),
                        countWhen(requested.and(salesOrder.urgency.eq(Urgency.URGENT))),
                        countWhen(approved),
                        countWhen(approved.and(overdue)),
                        countWhen(overdue),
                        countWhen(receivedRecently),
                        countWhen(closedRecently)))
                .from(salesOrder)
                .where(branchWarehouseIdEq(branchWarehouseId))
                .fetchOne();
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
