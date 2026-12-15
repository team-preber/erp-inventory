package com.preber.erpinventory.global.security;

import java.util.Objects;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 액세스 토큰에서 읽은 요청 사용자.
 *
 * @param userId      사용자 ID (JWT sub)
 * @param role        role claim에서 확인한 재고 서비스 역할
 * @param warehouseId 지점 역할의 소속 창고 ID (warehouseId claim). 본사 역할이거나 claim을 숫자로 읽을 수 없으면 null
 */
public record AuthenticatedUser(Long userId, Role role, Long warehouseId) {

    // 역할을 담는 JWT claim. 역할 애너테이션이 검사하는 권한도 같은 claim에서 만들어진다.
    private static final String ROLE_CLAIM = "role";
    // 지점 사용자의 소속 창고 ID(users.warehouse_id)를 담는 JWT claim. 본사 역할에는 없다.
    private static final String WAREHOUSE_ID_CLAIM = "warehouseId";

    public AuthenticatedUser {
        Objects.requireNonNull(role);
    }

    public static AuthenticatedUser from(Jwt jwt) {
        return new AuthenticatedUser(
                parseLong(jwt.getSubject()),
                Role.fromClaim(jwt.getClaimAsString(ROLE_CLAIM)),
                parseLong(jwt.getClaimAsString(WAREHOUSE_ID_CLAIM)));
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
