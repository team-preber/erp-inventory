package com.preber.erpinventory.global.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AuthenticatedUserTest {

    @Test
    @DisplayName("JWT 권한 중 재고에서 인식하는 역할이 없으면 접근을 거부한다")
    void rejectsAuthenticationWithoutRecognizedRoles() {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256").subject("1").build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(jwt, List.of(
                new SimpleGrantedAuthority("ROLE_UNKNOWN"), new SimpleGrantedAuthority("FACTOR_BEARER")));

        assertThatThrownBy(() -> AuthenticatedUser.from(authentication))
                .isInstanceOf(AccessDeniedException.class);
    }
}
