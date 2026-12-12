package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpinventory.warehouse.domain.model.WarehouseType;

/**
 * 창고 목록 검색 조건. null인 조건은 적용하지 않는다.
 *
 * @param keyword           창고명, 창고 코드 부분 일치. 대소문자를 무시하고 %, _, \ 는 글자 그대로 찾는다. 공백만 있으면 조건 없음
 * @param supplyWarehouseId 이 권역 창고를 담당 공급 창고로 둔 창고만 찾는다
 */
public record WarehouseSearchCondition(String keyword, WarehouseType type, Boolean active, Long supplyWarehouseId) {
}
