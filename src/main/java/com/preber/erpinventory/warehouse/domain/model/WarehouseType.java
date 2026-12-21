package com.preber.erpinventory.warehouse.domain.model;

import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.Locale;
import lombok.RequiredArgsConstructor;

/** 창고 유형. HQ는 권역 창고, BRANCH는 HQ에서 공급받는 지점 창고다. */
@RequiredArgsConstructor
public enum WarehouseType {
    HQ("WH-HQ-"),
    BRANCH("WH-BR-");

    private final String codePrefix;

    // 유형별 시퀀스에서 받은 일련번호로 창고 코드를 만든다.
    // 최소 3자리로 0을 채우고(WH-HQ-001), 999를 넘으면 자르지 않고 자리수를 늘린다(WH-HQ-1000).
    public String codeOf(long sequence) {
        return codePrefix + String.format(Locale.ROOT, "%03d", sequence); // Locale.ROOT를 지정해서 서버의 국가 및 언어 설정과 관계없이 항상 동일한 형식의 창고 코드 사용
    }

    // 담당 공급 창고의 유형 규칙. HQ는 담당 공급 창고가 없어야 하고(null), BRANCH는 HQ를 지정해야 한다.
    // 유형만 보므로 공급 창고를 잠그기 전에도 검사할 수 있다. 활성 여부는 Warehouse가 검증한다.
    public void validateSupplyType(WarehouseType supplyType) {
        boolean valid = switch (this) {
            case HQ -> supplyType == null;
            case BRANCH -> supplyType == HQ;
        };
        if (!valid) {
            throw new WarehouseException(WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
    }
}
