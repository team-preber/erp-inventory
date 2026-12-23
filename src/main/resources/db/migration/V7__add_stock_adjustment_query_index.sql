-- 파라미터로 전달되는 이동 유형을 포함하는 복합 인덱스. 최근 조정일을 인덱스에서 바로 찾는다.
CREATE INDEX idx_stock_movements_stock_type_created
    ON stock_movements (stock_id, movement_type, created_at DESC);
