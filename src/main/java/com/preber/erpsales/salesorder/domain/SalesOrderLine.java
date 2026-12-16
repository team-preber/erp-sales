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
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지점 발주 품목
 * SalesOrder 생성 시에만 만들어지고 이후 변경되지 않는다.
 */
@Getter
@Entity
@Table(
        name = "sales_order_lines",
        uniqueConstraints = {
                @UniqueConstraint(name = "UK_SO_LINES_ORDER_LINE", columnNames = {"sales_order_id", "line_number"}),
                @UniqueConstraint(name = "UK_SO_LINES_ORDER_ITEM", columnNames = {"sales_order_id", "item_id"})
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_id", nullable = false, updatable = false)
    private SalesOrder salesOrder;

    @Column(name = "line_number", nullable = false, updatable = false)
    private Integer lineNumber;

    @Column(name = "item_id", nullable = false, updatable = false)
    private Long itemId;

    @Column(name = "item_sku", nullable = false, updatable = false, length = 30)
    private String itemSku;

    @Column(name = "item_name", nullable = false, updatable = false, length = 100)
    private String itemName;

    @Column(name = "unit", nullable = false, updatable = false, length = 10)
    private String unit;

    @Column(name = "unit_price", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal unitPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "urgency", nullable = false, updatable = false, length = 10)
    private Urgency urgency;

    @Column(name = "quantity", nullable = false, updatable = false)
    private Long quantity;

    // SalesOrder 안에서만 생성
    SalesOrderLine(SalesOrder salesOrder, int lineNumber, SalesOrderLineDraft draft) {
        this.salesOrder = salesOrder;
        this.lineNumber = lineNumber;
        this.itemId = draft.itemId();
        this.itemSku = draft.itemSku();
        this.itemName = draft.itemName();
        this.unit = draft.unit();
        this.unitPrice = draft.unitPrice();
        this.urgency = draft.urgency();
        this.quantity = draft.quantity();
    }

    public boolean isUrgent() {
        return urgency == Urgency.URGENT;
    }
}
