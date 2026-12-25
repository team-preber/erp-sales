-- erp-sales Flyway V6: 판매 주문 조회 인덱스. V1에서 미뤄 둔 것을 부하 테스트 결과를 보고 추가

-- 본사 목록(SO-01): 최근 요청 순으로 읽다가 한 페이지를 채우면 멈춘다.
CREATE INDEX idx_sales_orders_requested
    ON sales_orders (requested_at DESC, id DESC);

-- 지점 목록(SO-01)과 지점 현황(SO-02)
CREATE INDEX idx_sales_orders_branch_requested
    ON sales_orders (branch_warehouse_id, requested_at DESC, id DESC);

-- 처리 대기(DA-02)는 상태별로 오래된 요청부터 읽는다. 목록의 상태 필터와 전체 건수, 현황에도 쓴다.
CREATE INDEX idx_sales_orders_status_requested
    ON sales_orders (status, requested_at, id);

-- 현황(SO-02)의 최근 도착 완료 건수
CREATE INDEX idx_sales_orders_received
    ON sales_orders (received_at)
    WHERE received_at IS NOT NULL;

-- 상세(SO-03)의 발주별 이력
CREATE INDEX idx_sales_order_histories_order
    ON sales_order_histories (sales_order_id);

-- 현황(SO-02)의 최근 반려, 취소 건수
CREATE INDEX idx_sales_order_histories_closed
    ON sales_order_histories (created_at)
    WHERE action IN ('REJECT', 'CANCEL');
