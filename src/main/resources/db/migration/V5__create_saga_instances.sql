-- erp-sales Flyway V5: 재고 반영 진행 상태(Saga). erp-common-saga의 erp-schema/saga.sql과 같게 유지
CREATE TABLE saga_instances (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    saga_id UUID NOT NULL UNIQUE,
    saga_type VARCHAR(100) NOT NULL,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    current_step VARCHAR(100) NOT NULL,
    context JSONB,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deadline_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    last_error TEXT,

    CHECK (status IN ('RUNNING', 'COMPLETED', 'COMPENSATING', 'COMPENSATED', 'FAILED'))
);

CREATE INDEX idx_saga_running_deadline
    ON saga_instances (deadline_at)
    WHERE status IN ('RUNNING', 'COMPENSATING');

-- 같은 업무 대상에 진행 중인 Saga는 하나만 둔다.
CREATE UNIQUE INDEX uk_saga_active
    ON saga_instances (saga_type, aggregate_type, aggregate_id)
    WHERE status IN ('RUNNING', 'COMPENSATING');
