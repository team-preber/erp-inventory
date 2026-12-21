-- 기록 시각 순으로 제한된 페이지를 읽고 날짜 범위 건수를 집계한다.
CREATE INDEX idx_stock_movements_created_id ON stock_movements (created_at DESC, id DESC);
