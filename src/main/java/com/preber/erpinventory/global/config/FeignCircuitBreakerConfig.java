package com.preber.erpinventory.global.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.cloud.openfeign.CircuitBreakerNameResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 서킷 브레이커의 이름과 기본 설정.
 * 회로는 Feign 클라이언트(contextId)마다 하나다. 기본 이름(메서드별)이면 호출이 드문 메서드는 최소 호출 수를 채우지 못해
 * 하위 서비스가 죽어도 회로가 열리지 않는다.
 * Spring Cloud 팩토리는 이름별 설정이 없으면 자체 기본값을 쓰므로 resilience4j.circuitbreaker.configs.default를 쓰게 맞춘다.
 */
@Configuration
public class FeignCircuitBreakerConfig {

    @Bean
    CircuitBreakerNameResolver circuitBreakerNameResolver() {
        // feignClientName에는 contextId가 들어온다(없으면 name)
        return (feignClientName, target, method) -> feignClientName;
    }

    @Bean
    Customizer<Resilience4JCircuitBreakerFactory> defaultCircuitBreakerConfig(CircuitBreakerRegistry registry) {
        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .circuitBreakerConfig(registry.getDefaultConfig())
                .build());
    }
}
