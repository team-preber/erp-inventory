package com.preber.erpinventory.stock.domain.repository;

import java.util.List;

/**
 * 부품 선택 목록 조회 조건.
 *
 * @param warehouseId  현재고를 붙일 창고
 * @param keyword      부품명, 부품 코드 부분 일치. 대소문자를 무시하고 글자 그대로 찾는다. 공백만 있으면 조건 없음
 * @param categoryIds  이 중 한 분류에 속한 부품만. 대분류로 거를 때는 대분류와 그 아래 분류 ID를 모두 담는다. null이면 조건 없음
 * @param shortageOnly 재고 행이 있고 현재고가 안전재고 미만인 부품만. 건수 집계에는 적용하지 않는다
 */
public record StockItemOptionCondition(Long warehouseId, String keyword, List<Long> categoryIds, boolean shortageOnly) {
}
