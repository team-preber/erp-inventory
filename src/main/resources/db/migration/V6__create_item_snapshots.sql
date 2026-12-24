CREATE TABLE item_snapshots (
    item_id BIGINT PRIMARY KEY,
    item_name VARCHAR(100) NOT NULL,
    safety_quantity BIGINT NOT NULL,
    active BOOLEAN NOT NULL,
    source_version BIGINT NOT NULL,
    synced_at TIMESTAMPTZ NOT NULL
);

COMMENT ON TABLE item_snapshots IS '조회용 부품 스냅샷 (Item 서비스에서 동기화)';
COMMENT ON COLUMN item_snapshots.source_version IS 'Item 서비스의 최신 처리 버전';
COMMENT ON COLUMN item_snapshots.synced_at IS '최신 버전을 Inventory에 반영한 일시';
