package com.preber.erpinventory.dashboard.application.service;

import com.preber.erpinventory.dashboard.api.dto.response.DailyActivityResponse;
import com.preber.erpinventory.dashboard.api.dto.response.RecentActivitySummaryResponse;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.repository.OrderMovementQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 대시보드의 최근 입출고 주문 수를 집계한다.
 * 활성 본사 창고의 PO 입고와 SO 출고만 주문 단위로 세고, 지점 입고, 현장 출고, 수동 조정, 창고 간 이동은 세지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardActivityService {

    // 서울 기준 오늘을 포함한 집계 일수
    private static final int RECENT_DAYS = 7;

    private final StockMovementRepository stockMovementRepository;
    private final Clock clock;

    public RecentActivitySummaryResponse getRecentActivity() {
        LocalDate today = BusinessDate.today(clock);
        LocalDate firstDay = today.minusDays(RECENT_DAYS - 1);
        Instant from = firstDay.atStartOfDay(BusinessDate.ZONE).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(BusinessDate.ZONE).toInstant();

        Map<LocalDate, List<OrderMovementQueryDto>> ordersByDate = stockMovementRepository.findHqOrderMovements(from, to)
                .stream()
                .collect(Collectors.groupingBy(order -> LocalDate.ofInstant(order.createdAt(), BusinessDate.ZONE)));

        // 이력이 없는 날도 0으로 채운다.
        List<DailyActivityResponse> days = firstDay.datesUntil(today.plusDays(1))
                .map(date -> {
                    List<OrderMovementQueryDto> orders = ordersByDate.getOrDefault(date, List.of());
                    return DailyActivityResponse.of(date, count(orders, StockMovementType.INBOUND),
                            count(orders, StockMovementType.OUTBOUND));
                })
                .toList();
        return RecentActivitySummaryResponse.from(days);
    }

    private static long count(List<OrderMovementQueryDto> orders, StockMovementType movementType) {
        return orders.stream().filter(order -> order.movementType() == movementType).count();
    }
}
