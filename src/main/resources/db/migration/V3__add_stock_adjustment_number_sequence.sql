-- 재고 조정 번호(ADJ-YYYY-NNNN) 일련번호. 연도는 서울 기준이며 연도가 바뀌어도 초기화하지 않는다.
-- 번호는 stock_movements.reference_number에 저장하고 별도 조정 테이블은 두지 않는다. 롤백으로 결번이 생길 수 있다.
CREATE SEQUENCE stock_adjustment_number_seq START WITH 1 INCREMENT BY 1 NO CYCLE;

COMMENT ON SEQUENCE stock_adjustment_number_seq IS '재고 조정 번호 일련번호';
COMMENT ON COLUMN stock_movements.reference_number IS 'PO/SO 주문번호, 현장 정비 작업번호(WO) 또는 서버 발급 재고 조정 번호(ADJ-YYYY-NNNN)';
