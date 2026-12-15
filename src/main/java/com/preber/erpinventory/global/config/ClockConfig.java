package com.preber.erpinventory.global.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 현재 시각. 날짜 계산은 쓰는 곳에서 Asia/Seoul을 지정한다. 테스트에서 시각을 고정할 수 있게 빈으로 둔다. */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
