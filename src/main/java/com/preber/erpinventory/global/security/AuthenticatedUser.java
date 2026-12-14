package com.preber.erpinventory.global.security;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * 액세스 토큰에서 읽은 요청 사용자.
 *
 * @param userId      사용자 ID (JWT sub)
 * @param role        인증 권한에서 확인한 재고 서비스 역할
 * @param warehouseId 지점 역할의 소속 창고 ID (warehouseId claim). 본사 역할이거나 claim을 숫자로 읽을 수 없으면 null
 */
public record AuthenticatedUser(Long userId, Role role, Long warehouseId) {

    // 지점 사용자의 소속 창고 ID(users.warehouse_id)를 담는 JWT claim. 본사 역할에는 없다.
    private static final String WAREHOUSE_ID_CLAIM = "warehouseId";

    public AuthenticatedUser {
        Objects.requireNonNull(role);
    }

    public static AuthenticatedUser from(JwtAuthenticationToken authentication) {
        Set<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        return new AuthenticatedUser(
                parseLong(authentication.getToken().getSubject()),
                Role.fromAuthorities(authorities),
                parseLong(authentication.getToken().getClaimAsString(WAREHOUSE_ID_CLAIM)));
    }

    public boolean branchUser() {
        return role == Role.BRANCH_MANAGER || branchStaff();
    }

    public boolean branchStaff() {
        return role == Role.BRANCH_STAFF;
    }

    // 값이 없거나 숫자로 읽을 수 없으면 null. 사용하는 쪽이 식별 실패로 처리한다.
    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
