package com.preber.erpinventory.global.security;

import java.util.Arrays;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;

/** 재고 API가 허용하는 요청 사용자 역할. */
public enum Role {
    // 여러 역할이 함께 있으면 기존 지점 창고 제한과 금액 숨김을 유지한다.
    BRANCH_STAFF,
    BRANCH_MANAGER,
    ADMIN,
    HQ_MANAGER,
    HQ_STAFF;

    static Role fromAuthorities(Set<String> authorities) {
        return Arrays.stream(values())
                .filter(role -> authorities.contains("ROLE_" + role.name()))
                .findFirst()
                .orElseThrow(() -> new AccessDeniedException("No recognized inventory role"));
    }
}
