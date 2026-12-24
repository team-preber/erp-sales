package com.preber.erpsales.salesorder.domain;

import com.preber.erpsales.global.entity.BaseTimeEntity;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지점 발주 (SO)
 * 상태 전이 규칙은 SalesOrderStatus가 가지고, 사용자의 동작(승인, 반려, 취소, 도착 확인)이 끝나면 이력을 1건 남긴다.
 * 재고 반영 결과를 기다리는 처리 중 상태로 바뀌거나 실패해 되돌아올 때는 이력을 남기지 않는다. 진행 과정은 Saga가 기록한다.
 * 입력 형식 검증(품목 수, 수량, 도착 희망일 범위, 사유 코드, 도착 일자 범위)은 요청 DTO와 서비스가 맡고,
 * 엔티티는 상태 전이 규칙만 검증한다.
 */
@Getter
@Entity
@Table(
        name = "sales_orders",
        uniqueConstraints = @UniqueConstraint(name = "UK_SALES_ORDERS_ORDER_NUMBER", columnNames = "order_number")
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrder extends BaseTimeEntity {

    private static final int NAME_MAX_LENGTH = 50;
    private static final int MEMO_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number", nullable = false, updatable = false, length = 20)
    private String orderNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private SalesOrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "urgency", nullable = false, updatable = false, length = 10)
    private Urgency urgency;

    @Column(name = "branch_warehouse_id", nullable = false, updatable = false)
    private Long branchWarehouseId;

    @Column(name = "branch_warehouse_name", nullable = false, updatable = false, length = NAME_MAX_LENGTH)
    private String branchWarehouseName;

    @Column(name = "shipping_warehouse_id", nullable = false, updatable = false)
    private Long shippingWarehouseId;

    @Column(name = "shipping_warehouse_name", nullable = false, updatable = false, length = NAME_MAX_LENGTH)
    private String shippingWarehouseName;

    @Column(name = "desired_arrival_date", nullable = false, updatable = false)
    private LocalDate desiredArrivalDate;

    @Column(name = "request_memo", updatable = false, length = MEMO_MAX_LENGTH)
    private String requestMemo;

    @Column(name = "requested_by_user_id", nullable = false, updatable = false)
    private Long requestedByUserId;

    @Column(name = "requested_by_name", nullable = false, updatable = false, length = NAME_MAX_LENGTH)
    private String requestedByName;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "approved_by_user_id")
    private Long approvedByUserId;

    @Column(name = "approved_by_name", length = NAME_MAX_LENGTH)
    private String approvedByName;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "arrival_date")
    private LocalDate arrivalDate;

    @Column(name = "arrival_memo", length = MEMO_MAX_LENGTH)
    private String arrivalMemo;

    @Column(name = "received_by_user_id")
    private Long receivedByUserId;

    @Column(name = "received_by_name", length = NAME_MAX_LENGTH)
    private String receivedByName;

    @Column(name = "received_at")
    private Instant receivedAt;

    // 동시에 승인, 반려, 취소, 도착 확인이 들어오면 나중 요청은 VERSION_CONFLICT(409)
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("lineNumber ASC")
    private List<SalesOrderLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("createdAt ASC, id ASC")
    private List<SalesOrderHistory> histories = new ArrayList<>();

    // 발주 요청 등록. 라인 번호는 입력 순서대로 1부터 부여하고, 긴급 라인이 하나라도 있으면 헤더도 긴급
    @Builder
    private SalesOrder(
            String orderNumber,
            Long branchWarehouseId,
            String branchWarehouseName,
            Long shippingWarehouseId,
            String shippingWarehouseName,
            LocalDate desiredArrivalDate,
            String requestMemo,
            Actor requester,
            Instant requestedAt,
            List<SalesOrderLineDraft> lines
    ) {
        this.orderNumber = orderNumber;
        this.status = SalesOrderStatus.REQUESTED;
        this.branchWarehouseId = branchWarehouseId;
        this.branchWarehouseName = branchWarehouseName;
        this.shippingWarehouseId = shippingWarehouseId;
        this.shippingWarehouseName = shippingWarehouseName;
        this.desiredArrivalDate = desiredArrivalDate;
        this.requestMemo = requestMemo;
        this.requestedByUserId = requester.userId();
        this.requestedByName = requester.name();
        this.requestedAt = requestedAt;
        addLines(lines);
        this.urgency = hasUrgentLine() ? Urgency.URGENT : Urgency.NORMAL;
        recordHistory(SalesOrderAction.REQUEST, null, null, null, requester, requestedAt);
    }

    // 승인 처리 시작. 출고 재고 반영 결과가 오면 approve 또는 failApproval로 끝낸다.
    public void startApproval() {
        transitTo(SalesOrderStatus.APPROVING);
    }

    // 출고 재고를 반영하지 못해 승인 전으로 되돌림
    public void failApproval() {
        revertTo(SalesOrderStatus.APPROVING);
    }

    // 도착 처리 시작. 입고 재고 반영 결과가 오면 receive 또는 failReceiving으로 끝낸다.
    public void startReceiving() {
        transitTo(SalesOrderStatus.RECEIVING);
    }

    // 입고 재고를 반영하지 못해 도착 확인 전으로 되돌림
    public void failReceiving() {
        revertTo(SalesOrderStatus.RECEIVING);
    }

    // 승인 = 출고. 출고 창고 재고 차감은 서비스가 Inventory에 요청해 처리
    public void approve(Actor approver, Instant approvedAt) {
        SalesOrderStatus previous = transitTo(SalesOrderStatus.APPROVED);
        this.approvedByUserId = approver.userId();
        this.approvedByName = approver.name();
        this.approvedAt = approvedAt;
        recordHistory(SalesOrderAction.APPROVE, previous, null, null, approver, approvedAt);
    }

    // 반려. 사유 코드 형식과 OTHER일 때 메모 필수 검증은 요청 DTO 몫
    public void reject(Actor rejecter, String reasonCode, String memo, Instant rejectedAt) {
        SalesOrderStatus previous = transitTo(SalesOrderStatus.REJECTED);
        recordHistory(SalesOrderAction.REJECT, previous, reasonCode, memo, rejecter, rejectedAt);
    }

    // 요청 취소. 사유 코드 형식 검증은 요청 DTO 몫
    public void cancel(Actor canceler, String reasonCode, String memo, Instant canceledAt) {
        SalesOrderStatus previous = transitTo(SalesOrderStatus.CANCELED);
        recordHistory(SalesOrderAction.CANCEL, previous, reasonCode, memo, canceler, canceledAt);
    }

    // 도착 확인. 도착 일자 범위(승인일 ~ 오늘) 검증은 서비스 몫, 지점 창고 재고 증가는 서비스가 처리
    public void receive(Actor receiver, LocalDate arrivalDate, String arrivalMemo, Instant receivedAt) {
        SalesOrderStatus previous = transitTo(SalesOrderStatus.RECEIVED);
        this.arrivalDate = arrivalDate;
        this.arrivalMemo = arrivalMemo;
        this.receivedByUserId = receiver.userId();
        this.receivedByName = receiver.name();
        this.receivedAt = receivedAt;
        recordHistory(SalesOrderAction.RECEIVE, previous, null, arrivalMemo, receiver, receivedAt);
    }

    public List<SalesOrderLine> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public List<SalesOrderHistory> getHistories() {
        return Collections.unmodifiableList(histories);
    }

    // 허용되지 않는 전이는 INVALID_STATUS. 이력에 남길 이전 상태를 돌려준다.
    // 처리 중 상태는 이력에 없으므로, 앞 이력과 이어지도록 재고 반영을 요청하기 전 상태를 돌려준다.
    private SalesOrderStatus transitTo(SalesOrderStatus target) {
        if (!status.canTransitTo(target)) {
            throw new SalesException(SalesErrorCode.INVALID_STATUS);
        }
        SalesOrderStatus previous = this.status.beforeStockRequest();
        this.status = target;
        return previous;
    }

    private void revertTo(SalesOrderStatus inProgress) {
        if (status != inProgress) {
            throw new SalesException(SalesErrorCode.INVALID_STATUS);
        }
        this.status = inProgress.beforeStockRequest();
    }

    private void addLines(List<SalesOrderLineDraft> drafts) {
        int lineNumber = 1;
        for (SalesOrderLineDraft draft : drafts) {
            this.lines.add(new SalesOrderLine(this, lineNumber, draft));
            lineNumber++;
        }
    }

    private boolean hasUrgentLine() {
        return lines.stream().anyMatch(SalesOrderLine::isUrgent);
    }

    private void recordHistory(
            SalesOrderAction action,
            SalesOrderStatus previousStatus,
            String reasonCode,
            String memo,
            Actor actor,
            Instant createdAt
    ) {
        this.histories.add(new SalesOrderHistory(
                this, action, previousStatus, this.status, reasonCode, memo, actor, createdAt));
    }
}
