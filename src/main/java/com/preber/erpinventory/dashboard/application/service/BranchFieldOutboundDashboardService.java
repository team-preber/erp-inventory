package com.preber.erpinventory.dashboard.application.service;

import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import com.preber.erpinventory.dashboard.api.dto.response.BranchFieldOutboundDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundKpiResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundMovementResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundSummaryResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.repository.FieldOutboundWorkOrderQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 지점 대시보드의 현장 출고 카드와 내역. 지점 사용자의 소속 창고 이력만 본다.
 * 등록 방식(바코드, 수동)과 관계없이 원천 유형이 FIELD_OUTBOUND인 이력이 대상이다.
 * 건수는 고유 작업 번호 수이며, 작업 번호의 가장 이른 기록 시각의 서울 날짜로 오늘과 최근 7일을 나눈다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BranchFieldOutboundDashboardService {

    // 서울 기준 오늘을 포함한 KPI 집계 일수. 선택 기간은 이 범위 안에 있다.
    private static final int KPI_DAYS = 7;
    // 내역에 내려 주는 최대 행 수. 한 행 더 읽어 더 있는지 판단한다.
    private static final int MOVEMENT_LIMIT = 100;

    private final StockMovementRepository stockMovementRepository;
    private final StockItemReader stockItemReader;
    private final StockActorReader stockActorReader;
    private final Clock clock;

    public BranchFieldOutboundDashboardResponse getFieldOutbounds(DashboardPeriod period, AuthenticatedUser user) {
        // 지점 역할인데 소속 창고 ID가 없으면 StockAccessScope가 BRANCH_WAREHOUSE_NOT_FOUND(404)로 막는다.
        Long warehouseId = StockAccessScope.of(user).warehouseId();
        boolean amountVisible = !user.branchStaff();

        LocalDate today = BusinessDate.today(clock);
        LocalDate kpiStartDate = today.minusDays(KPI_DAYS - 1L);
        LocalDate periodStartDate = period.startDate(today);
        Instant to = startOf(today.plusDays(1));

        List<FieldOutboundWorkOrderQueryDto> workOrders =
                stockMovementRepository.summarizeFieldOutboundWorkOrders(warehouseId, startOf(kpiStartDate), to);
        List<FieldOutboundWorkOrderQueryDto> todayWorkOrders = since(workOrders, today);
        List<FieldOutboundWorkOrderQueryDto> periodWorkOrders = since(workOrders, periodStartDate);

        FieldOutboundKpiResponse kpi = new FieldOutboundKpiResponse(
                todayWorkOrders.size(), totalQuantityOf(todayWorkOrders), workOrders.size());
        FieldOutboundSummaryResponse summary = new FieldOutboundSummaryResponse(
                periodWorkOrders.size(),
                totalQuantityOf(periodWorkOrders),
                reasonCountsOf(periodWorkOrders),
                amountVisible ? totalAmountOf(periodWorkOrders) : null);

        List<StockMovement> fetched = stockMovementRepository.findFieldOutbounds(
                warehouseId, startOf(periodStartDate), to, MOVEMENT_LIMIT + 1);
        boolean hasMore = fetched.size() > MOVEMENT_LIMIT;
        List<StockMovement> movements = hasMore ? fetched.subList(0, MOVEMENT_LIMIT) : fetched;

        return new BranchFieldOutboundDashboardResponse(period, periodStartDate, today, kpi, summary,
                movementsOf(movements, amountVisible), hasMore);
    }

    private List<FieldOutboundMovementResponse> movementsOf(List<StockMovement> movements, boolean amountVisible) {
        if (movements.isEmpty()) {
            return List.of();
        }
        Map<Long, ItemResponse> items = stockItemReader.readItems(movements.stream()
                .map(movement -> movement.getStock().getItemId())
                .toList());
        Map<Long, UserResponse> actors = readActors(movements);
        return movements.stream()
                .map(movement -> FieldOutboundMovementResponse.of(movement,
                        items.get(movement.getStock().getItemId()),
                        actors.get(movement.getActorUserId()),
                        amountVisible))
                .toList();
    }

    // 처리자 사번과 이름은 재고 DB에 없어 User 서비스에서 고유 처리자마다 한 번씩 읽는다.
    // User 내부 API는 단건 조회만 있어 처리자 수만큼 호출한다. 재고 이력에 처리자 스냅샷 컬럼이 생기면 이 메서드와 User 호출을 없앤다.
    private Map<Long, UserResponse> readActors(List<StockMovement> movements) {
        Map<Long, UserResponse> actors = new HashMap<>();
        for (StockMovement movement : movements) {
            actors.computeIfAbsent(movement.getActorUserId(), stockActorReader::readActor);
        }
        return actors;
    }

    // 작업 번호의 가장 이른 기록 시각이 서울 날짜 startDate 이후인 작업 번호. 집계 범위가 오늘까지라 끝은 따로 거르지 않는다.
    private static List<FieldOutboundWorkOrderQueryDto> since(List<FieldOutboundWorkOrderQueryDto> workOrders,
                                                             LocalDate startDate) {
        return workOrders.stream()
                .filter(workOrder -> !LocalDate.ofInstant(workOrder.firstCreatedAt(), BusinessDate.ZONE)
                        .isBefore(startDate))
                .toList();
    }

    private static long totalQuantityOf(List<FieldOutboundWorkOrderQueryDto> workOrders) {
        return workOrders.stream().mapToLong(FieldOutboundWorkOrderQueryDto::totalQuantity).sum();
    }

    private static long totalAmountOf(List<FieldOutboundWorkOrderQueryDto> workOrders) {
        return workOrders.stream().mapToLong(FieldOutboundWorkOrderQueryDto::totalAmount).sum();
    }

    // 네 사유를 모두 0으로 채운 뒤 센다. 사유 컬럼은 FieldOutboundReason 이름으로 저장되며, 모르는 값은 세지 않는다.
    private static Map<FieldOutboundReason, Long> reasonCountsOf(List<FieldOutboundWorkOrderQueryDto> workOrders) {
        Map<FieldOutboundReason, Long> counts = new EnumMap<>(FieldOutboundReason.class);
        for (FieldOutboundReason reason : FieldOutboundReason.values()) {
            counts.put(reason, 0L);
        }
        for (FieldOutboundWorkOrderQueryDto workOrder : workOrders) {
            Arrays.stream(FieldOutboundReason.values())
                    .filter(reason -> reason.name().equals(workOrder.reason()))
                    .findFirst()
                    .ifPresent(reason -> counts.merge(reason, 1L, Long::sum));
        }
        return counts;
    }

    private static Instant startOf(LocalDate date) {
        return date.atStartOfDay(BusinessDate.ZONE).toInstant();
    }
}
