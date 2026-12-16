package com.preber.erpsales.salesorder.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지점 발주 변경 이력 (append-only)
 * created_at은 JPA Auditing 대신 동작 시각을 그대로 넣어 헤더의 requested_at, approved_at 등과 같은 값을 가진다.
 */
@Getter
@Entity
@Table(name = "sales_order_histories")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrderHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_id", nullable = false, updatable = false)
    private SalesOrder salesOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 20)
    private SalesOrderAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", updatable = false, length = 10)
    private SalesOrderStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, updatable = false, length = 10)
    private SalesOrderStatus newStatus;

    @Column(name = "reason_code", updatable = false, length = 20)
    private String reasonCode;

    @Column(name = "memo", updatable = false, length = 500)
    private String memo;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private Long actorUserId;

    @Column(name = "actor_name", nullable = false, updatable = false, length = 50)
    private String actorName;

    @Column(name = "actor_role", nullable = false, updatable = false, length = 20)
    private String actorRole;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // SalesOrder 안에서만 생성
    SalesOrderHistory(
            SalesOrder salesOrder,
            SalesOrderAction action,
            SalesOrderStatus previousStatus,
            SalesOrderStatus newStatus,
            String reasonCode,
            String memo,
            Actor actor,
            Instant createdAt
    ) {
        this.salesOrder = salesOrder;
        this.action = action;
        this.previousStatus = previousStatus;
        this.newStatus = newStatus;
        this.reasonCode = reasonCode;
        this.memo = memo;
        this.actorUserId = actor.userId();
        this.actorName = actor.name();
        this.actorRole = actor.role();
        this.createdAt = createdAt;
    }
}
