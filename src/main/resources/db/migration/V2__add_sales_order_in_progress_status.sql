-- erp-sales Flyway V2: Inventory 재고 반영 결과를 기다리는 상태 추가 (승인 처리 중, 도착 처리 중)
ALTER TABLE sales_orders
    DROP CONSTRAINT CK_SALES_ORDERS_STATUS;

ALTER TABLE sales_orders
    ADD CONSTRAINT CK_SALES_ORDERS_STATUS
        CHECK (status IN ('REQUESTED', 'APPROVING', 'APPROVED', 'REJECTED', 'CANCELED', 'RECEIVING', 'RECEIVED'));

COMMENT ON COLUMN sales_orders.status IS '상태 (REQUESTED, APPROVING(출고 재고 반영 대기), APPROVED(출고 완료, 도착 대기), REJECTED, CANCELED, RECEIVING(입고 재고 반영 대기), RECEIVED)';
