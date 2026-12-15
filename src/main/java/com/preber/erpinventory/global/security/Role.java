package com.preber.erpinventory.global.security;

import java.util.Arrays;
import org.springframework.security.access.AccessDeniedException;

/** 재고 API가 허용하는 요청 사용자 역할. */
public enum Role {
    BRANCH_STAFF,
    BRANCH_MANAGER,
    ADMIN,
    HQ_MANAGER,
    HQ_STAFF;

    // role claim 값이 재고 역할 하나와 정확히 같아야 한다. 없거나 모르는 값이면 403이다.
    static Role fromClaim(String claim) {
        return Arrays.stream(values())
                .filter(role -> role.name().equals(claim))
                .findFirst()
                .orElseThrow(() -> new AccessDeniedException("Inventory role is required"));
    }
}
