package com.preber.erpinventory.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.auditing.DateTimeProvider;

class JpaAuditingConfigTest {

    @Test
    @DisplayName("기록 시각은 Clock의 현재 시각을 DB 정밀도인 마이크로초로 버린 값이다")
    void truncatesToMicros() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T00:00:00.123456789Z"), ZoneOffset.UTC);

        DateTimeProvider provider = new JpaAuditingConfig().auditingDateTimeProvider(clock);

        assertThat(provider.getNow()).contains(Instant.parse("2026-12-16T00:00:00.123456Z"));
    }
}
