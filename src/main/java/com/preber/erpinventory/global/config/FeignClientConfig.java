package com.preber.erpinventory.global.config;

import feign.RequestInterceptor;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * 다른 서비스를 호출하는 OpenFeign 클라이언트 설정.
 * 요청한 사용자의 액세스 토큰을 그대로 전달한다.
 */
@Configuration
@EnableFeignClients(basePackages = "com.preber.erpinventory")
public class FeignClientConfig {

    // 같은 스레드의 보안 문맥에서 토큰을 꺼내므로 Feign 호출을 다른 스레드로 넘기면 토큰이 빠진다.
    @Bean
    RequestInterceptor bearerTokenRelayInterceptor() {
        return template -> {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
                template.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtAuthentication.getToken().getTokenValue());
            }
        };
    }
}
