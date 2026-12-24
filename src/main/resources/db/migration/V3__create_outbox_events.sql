-- erp-sales Flyway V3: 발행할 메시지(Outbox). erp-common-outbox의 erp-schema/outbox.sql과 같게 유지
CREATE TABLE outbox_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id BIGINT NOT NULL,
    aggregate_version BIGINT,
    event_type VARCHAR(100) NOT NULL,
    event_version INTEGER NOT NULL DEFAULT 1,
    topic VARCHAR(249) NOT NULL,
    message_type VARCHAR(20) NOT NULL DEFAULT 'EVENT',
    correlation_id UUID,
    causation_id UUID,
    payload JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processing_token UUID,
    locked_until TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ,

    CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED')),
    CHECK (message_type IN ('COMMAND', 'EVENT')),
    CHECK (attempt_count >= 0),
    CHECK (event_version >= 1)
);

CREATE INDEX idx_outbox_pending
    ON outbox_events (next_retry_at, id)
    WHERE status = 'PENDING';

CREATE INDEX idx_outbox_processing
    ON outbox_events (locked_until)
    WHERE status = 'PROCESSING';

CREATE INDEX idx_outbox_published
    ON outbox_events (published_at)
    WHERE status = 'PUBLISHED';

CREATE INDEX idx_outbox_correlation_id
    ON outbox_events (correlation_id)
    WHERE correlation_id IS NOT NULL;
