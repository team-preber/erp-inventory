-- erp-common-inbox의 erp-schema/inbox.sql을 복사한 것. 처리한 Kafka 메시지를 기록해 중복 처리를 막는다.
CREATE TABLE inbox_events (
    consumer_name VARCHAR(100) NOT NULL,
    event_id UUID NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (consumer_name, event_id)
);

CREATE INDEX idx_inbox_processed_at
    ON inbox_events (processed_at);
