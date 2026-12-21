package com.preber.erpinventory.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

class AuthenticatedUserTest {

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("7");
    }

    @Test
    @DisplayName("sub, role, warehouseId claim으로 요청 사용자를 만든다")
    void readsClaims() {
        AuthenticatedUser user = AuthenticatedUser.from(token()
                .claim("role", "BRANCH_STAFF").claim("warehouseId", 20).build());

        assertThat(user).isEqualTo(new AuthenticatedUser(7L, Role.BRANCH_STAFF, 20L));
    }

    @Test
    @DisplayName("warehouseId claim이 없거나 숫자가 아니면 소속 창고는 null이다")
    void leavesWarehouseIdNullWhenClaimIsMissingOrInvalid() {
        assertThat(AuthenticatedUser.from(token().claim("role", "ADMIN").build()).warehouseId()).isNull();
        assertThat(AuthenticatedUser.from(token().claim("role", "BRANCH_MANAGER").claim("warehouseId", "abc").build())
                .warehouseId()).isNull();
    }

    @ParameterizedTest(name = "role {0}")
    @NullSource
    @ValueSource(strings = {"UNKNOWN", "ADMIN HQ_MANAGER", "admin"})
    @DisplayName("role claim이 없거나 재고 역할 하나와 정확히 같지 않으면 접근을 거부한다")
    void rejectsUnrecognizedRole(String role) {
        Jwt.Builder builder = token();
        if (role != null) {
            builder.claim("role", role);
        }
        Jwt jwt = builder.build();

        assertThatThrownBy(() -> AuthenticatedUser.from(jwt)).isInstanceOf(AccessDeniedException.class);
    }
}
