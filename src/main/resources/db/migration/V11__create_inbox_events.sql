-- 처리한 Kafka 메시지 기록. erp-common-inbox의 erp-schema/inbox.sql과 같게 유지한다.
CREATE TABLE inbox_events (
    consumer_name VARCHAR(100) NOT NULL,
    event_id UUID NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (consumer_name, event_id)
);

CREATE INDEX idx_inbox_processed_at
    ON inbox_events (processed_at);
