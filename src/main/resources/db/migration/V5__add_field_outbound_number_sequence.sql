-- 현장 출고 작업 번호(WO-YYYY-NNNN) 일련번호. 연도는 서울 기준이며 연도가 바뀌어도 초기화하지 않는다.
-- 번호는 한 번의 출고 등록에 속한 모든 원장의 stock_movements.reference_number에 같은 값으로 저장한다. 롤백으로 결번이 생길 수 있다.
CREATE SEQUENCE field_outbound_number_seq START WITH 1 INCREMENT BY 1 NO CYCLE;

COMMENT ON SEQUENCE field_outbound_number_seq IS '현장 출고 작업 번호 일련번호';
