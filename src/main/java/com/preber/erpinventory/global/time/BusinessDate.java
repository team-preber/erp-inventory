package com.preber.erpinventory.global.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 업무 날짜(오늘, 연도)는 서버 시간대와 관계없이 서울 기준으로 계산한다. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class BusinessDate {

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    public static LocalDate today(Clock clock) {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }
}
