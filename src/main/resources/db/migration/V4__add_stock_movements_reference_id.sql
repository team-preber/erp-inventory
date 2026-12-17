ALTER TABLE stock_movements ADD COLUMN reference_id BIGINT;
ALTER TABLE stock_movements ALTER COLUMN idempotency_key DROP NOT NULL;
-- PO, SO 원장의 중복 반영 방지 (주문 라인별 1회). INT-05 조회에도 쓴다.
CREATE UNIQUE INDEX UK_STOCK_MOVEMENTS_REFERENCE_LINE
    ON stock_movements (reference_type, reference_id, reference_line_number, movement_type)
    WHERE reference_id IS NOT NULL;
COMMENT ON COLUMN stock_movements.reference_id IS 'PO/SO 원천 주문 ID (서비스 간 논리 참조, FK 없음)';
COMMENT ON COLUMN stock_movements.idempotency_key IS '클라이언트 요청 멱등 키 (재고 조정 ADJ:{키}). PO, SO 원장은 NULL';
