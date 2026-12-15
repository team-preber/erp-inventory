-- 재고 조정(ADJUST) 사유가 OTHER(기타)이면 메모를 공백 제외 필수로 받는다.
-- btrim은 일반 공백만 지우므로, 탭과 개행만 있는 메모까지 막도록 공백이 아닌 문자가 있는지 정규식으로 확인한다.
-- 사용자 응답(400)은 애플리케이션 검증이 담당하고, 이 제약은 다른 경로로 들어오는 행까지 막는 마지막 방어선이다.
-- 사유 코드 목록(StockAdjustmentReason)은 값이 늘 수 있어 CHECK로 고정하지 않는다.
ALTER TABLE stock_movements
    ADD CONSTRAINT CK_STOCK_MOVEMENTS_ADJUST_OTHER_MEMO CHECK (
        NOT (movement_type = 'ADJUST' AND reason = 'OTHER')
        OR (memo IS NOT NULL AND memo ~ '\S')
    );

COMMENT ON COLUMN stock_movements.reason IS '재고 변경 사유 (ADJUST는 StockAdjustmentReason 코드: MISSING_RECEIPT, DAMAGE, STOCKTAKE, RETURN, OTHER)';
COMMENT ON COLUMN stock_movements.memo IS '메모 (ADJUST이고 reason이 OTHER면 공백 제외 필수, 최대 500자)';
