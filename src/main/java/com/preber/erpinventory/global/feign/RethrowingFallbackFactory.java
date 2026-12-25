package com.preber.erpinventory.global.feign;

import java.lang.reflect.Proxy;
import org.springframework.cloud.openfeign.FallbackFactory;

/**
 * 서킷 브레이커가 넘긴 예외를 그대로 다시 던지는 Feign 폴백.
 * 폴백이 없으면 Spring Cloud가 모든 예외를 NoFallbackAvailableException으로 감싸 FeignException 처리가
 * 동작하지 않으므로, 원래 예외(FeignException, CallNotPermittedException)를 넘긴다.
 * 클라이언트마다 타입을 고정한 하위 클래스를 빈으로 두고 @FeignClient의 fallbackFactory로 지정한다.
 */
public abstract class RethrowingFallbackFactory<T> implements FallbackFactory<T> {

    private final Class<T> clientType;

    protected RethrowingFallbackFactory(Class<T> clientType) {
        this.clientType = clientType;
    }

    @Override
    public T create(Throwable cause) {
        Object fallback = Proxy.newProxyInstance(clientType.getClassLoader(), new Class<?>[] {clientType},
                (proxy, method, args) -> switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> clientType.getSimpleName() + " 폴백";
                    default -> throw rethrowable(cause);
                });
        return clientType.cast(fallback);
    }

    private static RuntimeException rethrowable(Throwable cause) {
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(cause);
    }
}
