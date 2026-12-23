-- 부품 선택 목록을 Inventory DB에서 거르고 정렬하기 위한 값. 배포 전 행은 비어 있고 전체 동기화로 채운다.
ALTER TABLE item_snapshots
    ADD COLUMN sku VARCHAR(30),
    ADD COLUMN category_id BIGINT;

COMMENT ON COLUMN item_snapshots.sku IS '부품 코드';
COMMENT ON COLUMN item_snapshots.category_id IS '부품이 속한 분류 ID';

-- 분류 조건은 category_id IN (대분류와 그 아래 분류들)로 거른다. 목록이 길어도 인덱스로 찾게 한다.
CREATE INDEX idx_item_snapshots_category_id ON item_snapshots (category_id);
