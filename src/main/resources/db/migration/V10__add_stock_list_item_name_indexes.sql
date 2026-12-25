-- 재고 목록의 부품명 정렬이 부품명 순서대로 읽다가 한 페이지만 채우고 멈추게 한다.
CREATE INDEX idx_item_snapshots_item_name ON item_snapshots (item_name);
-- 부품명 순서로 읽은 부품마다 창고별 재고를 찾는다.
CREATE INDEX idx_stocks_item_id ON stocks (item_id);
