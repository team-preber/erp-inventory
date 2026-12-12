package com.preber.erpinventory.warehouse.domain.model;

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
        return codePrefix + String.format("%03d", sequence);
    }
}
