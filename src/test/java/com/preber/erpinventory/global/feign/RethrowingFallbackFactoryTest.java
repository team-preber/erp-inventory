package com.preber.erpinventory.global.feign;

import static com.preber.erpinventory.support.CircuitBreakerFixture.callNotPermitted;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RethrowingFallbackFactoryTest {

    interface SampleClient {
        String call(Long id);
    }

    static class SampleFallbackFactory extends RethrowingFallbackFactory<SampleClient> {
        SampleFallbackFactory() {
            super(SampleClient.class);
        }
    }

    private final SampleFallbackFactory factory = new SampleFallbackFactory();

    @Test
    @DisplayName("폴백 메서드는 받은 런타임 예외를 같은 객체로 다시 던진다")
    void rethrowsSameRuntimeException() {
        IllegalArgumentException cause = new IllegalArgumentException("503");

        assertThatThrownBy(() -> factory.create(cause).call(1L)).isSameAs(cause);
    }

    @Test
    @DisplayName("열린 회로의 CallNotPermittedException도 그대로 던진다")
    void rethrowsCallNotPermitted() {
        CallNotPermittedException cause = callNotPermitted();

        assertThatThrownBy(() -> factory.create(cause).call(1L)).isSameAs(cause);
    }

    @Test
    @DisplayName("체크 예외는 IllegalStateException으로 감싼다")
    void wrapsCheckedException() {
        IOException cause = new IOException("x");

        assertThatThrownBy(() -> factory.create(cause).call(1L))
                .isInstanceOf(IllegalStateException.class)
                .hasCause(cause);
    }
}
