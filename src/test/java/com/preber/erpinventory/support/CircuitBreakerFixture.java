package com.preber.erpinventory.support;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** 서킷 브레이커가 호출을 막았을 때 Feign 클라이언트가 던지는 예외를 만든다. */
public final class CircuitBreakerFixture {

    private CircuitBreakerFixture() {
    }

    public static CallNotPermittedException callNotPermitted() {
        return CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("test"));
    }
}
