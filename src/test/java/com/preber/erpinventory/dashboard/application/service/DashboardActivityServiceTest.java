package com.preber.erpinventory.dashboard.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.preber.erpinventory.dashboard.api.dto.response.ActivityTotalsResponse;
import com.preber.erpinventory.dashboard.api.dto.response.DailyActivityResponse;
import com.preber.erpinventory.dashboard.api.dto.response.RecentActivitySummaryResponse;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.repository.OrderMovementQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DashboardActivityServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T03:00:00Z"), ZoneOffset.UTC);

    @Mock
    private StockMovementRepository stockMovementRepository;

    private DashboardActivityService service;

    @BeforeEach
    void setUp() {
        service = new DashboardActivityService(stockMovementRepository, CLOCK);
    }

    @Test
    @DisplayName("서울 기준 오늘을 포함한 7일의 시작 0시부터 다음 날 0시 전까지 조회한다")
    void queriesSevenSeoulDays() {
        given(stockMovementRepository.findHqOrderMovements(any(), any())).willReturn(List.of());

        service.getRecentActivity();

        verify(stockMovementRepository).findHqOrderMovements(
                Instant.parse("2026-12-13T15:00:00Z"), Instant.parse("2026-12-20T15:00:00Z"));
    }

    @Test
    @DisplayName("이력이 없는 날도 0으로 채워 날짜 오름차순 7일을 반환한다")
    void fillsSevenDaysAscendingWithZero() {
        given(stockMovementRepository.findHqOrderMovements(any(), any())).willReturn(List.of());

        RecentActivitySummaryResponse result = service.getRecentActivity();

        assertThat(result.days()).extracting(DailyActivityResponse::date).containsExactly(
                LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16),
                LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 19),
                LocalDate.of(2026, 12, 20));
        assertThat(result.days()).allSatisfy(day -> {
            assertThat(day.inboundCount()).isZero();
            assertThat(day.outboundCount()).isZero();
        });
        assertThat(result.totals()).isEqualTo(new ActivityTotalsResponse(0, 0));
    }

    @Test
    @DisplayName("주문은 기록 시각의 서울 날짜로 나눠 유형별로 세고 합계를 낸다")
    void bucketsBySeoulDate() {
        given(stockMovementRepository.findHqOrderMovements(any(), any())).willReturn(List.of(
                new OrderMovementQueryDto(StockMovementType.INBOUND, 1L, Instant.parse("2026-12-19T15:00:00Z")),
                new OrderMovementQueryDto(StockMovementType.INBOUND, 3L, Instant.parse("2026-12-20T02:00:00Z")),
                new OrderMovementQueryDto(StockMovementType.OUTBOUND, 2L, Instant.parse("2026-12-19T14:59:59Z"))));

        RecentActivitySummaryResponse result = service.getRecentActivity();

        assertThat(result.days().get(5)).isEqualTo(new DailyActivityResponse(LocalDate.of(2026, 12, 19), 0, 1));
        assertThat(result.days().get(6)).isEqualTo(new DailyActivityResponse(LocalDate.of(2026, 12, 20), 2, 0));
        assertThat(result.totals()).isEqualTo(new ActivityTotalsResponse(2, 1));
    }
}
