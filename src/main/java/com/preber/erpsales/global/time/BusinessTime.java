package com.preber.erpsales.global.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 업무 날짜와 연도는 한국 시간 기준
 * 저장 시각은 UTC Instant로 두고, 날짜 판단(도착 희망일, 지연, 채번 연도)만 서울 날짜로 바꾼다.
 */
public final class BusinessTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private BusinessTime() {
    }

    public static LocalDate today(Clock clock) {
        return dateOf(clock.instant());
    }

    public static LocalDate dateOf(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    public static int yearOf(Instant instant) {
        return instant.atZone(ZONE).getYear();
    }

    // 서울 날짜의 시작 시각(00:00 +09:00)
    public static Instant startOf(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }
}
