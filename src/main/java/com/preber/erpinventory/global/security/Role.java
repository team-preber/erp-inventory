package com.preber.erpinventory.global.security;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;

/** 재고 API가 허용하는 요청 사용자 역할. */
public enum Role {
    BRANCH_STAFF,
    BRANCH_MANAGER,
    ADMIN,
    HQ_MANAGER,
    HQ_STAFF;

    static Role fromAuthorities(Set<String> authorities) {
        List<Role> matches = Arrays.stream(values())
                .filter(role -> authorities.contains("ROLE_" + role.name()))
                .toList();
        if (matches.size() != 1) {
            throw new AccessDeniedException("Exactly one inventory role is required");
        }
        return matches.getFirst();
    }
}
