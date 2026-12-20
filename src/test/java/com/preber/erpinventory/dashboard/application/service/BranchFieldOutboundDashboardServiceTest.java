package com.preber.erpinventory.dashboard.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stockWithId;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.fieldOutbound;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.withId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import com.preber.erpinventory.dashboard.api.dto.response.BranchFieldOutboundDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundKpiResponse;
import com.preber.erpinventory.dashboard.api.dto.response.FieldOutboundMovementResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.user.StockActorReader;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.repository.FieldOutboundWorkOrderQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BranchFieldOutboundDashboardServiceTest {

    private static final AuthenticatedUser BRANCH_MANAGER = new AuthenticatedUser(2L, Role.BRANCH_MANAGER, 20L);
    private static final AuthenticatedUser BRANCH_STAFF = new AuthenticatedUser(3L, Role.BRANCH_STAFF, 20L);
    // 2026-12-14 10:00 (서울)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T01:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    // 2026-12-14 00:00 (서울)
    private static final Instant TODAY_START = Instant.parse("2026-12-13T15:00:00Z");
    // 2026-12-08 00:00 (서울), 오늘 포함 최근 7일의 시작
    private static final Instant LAST_7_DAYS_START = Instant.parse("2026-12-07T15:00:00Z");
    // 2026-12-15 00:00 (서울)
    private static final Instant TOMORROW_START = Instant.parse("2026-12-14T15:00:00Z");

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private StockItemReader stockItemReader;

    @Mock
    private StockActorReader stockActorReader;

    private BranchFieldOutboundDashboardService service;

    private final Warehouse seoul = hqWithId(1L, "WH-HQ-001", "서울 창고");
    private final Warehouse gangnam = branchWithId(20L, "WH-BR-001", "강남지점", seoul);
    private final Stock brakePad = stockWithId(101L, gangnam, 214L, "BRK-PAD", 10, 0, 1);
    private final Stock engineOil = stockWithId(102L, gangnam, 215L, "ENG-OIL", 10, 0, 1);

    @BeforeEach
    void setUp() {
        service = new BranchFieldOutboundDashboardService(stockMovementRepository, stockItemReader, stockActorReader,
                CLOCK);
    }

    private static FieldOutboundWorkOrderQueryDto workOrder(String number, FieldOutboundReason reason,
                                                            Instant firstCreatedAt, long quantity, long amount) {
        return new FieldOutboundWorkOrderQueryDto(number, reason.name(), firstCreatedAt, quantity, amount);
    }

    private static StockMovement movement(Long id, Stock stock, String workOrderNumber, long delta, long unitPrice,
                                          Long actorUserId, Instant createdAt) {
        return withId(fieldOutbound(stock, workOrderNumber, "REPAIR", delta, unitPrice, actorUserId), id, createdAt);
    }

    private static ItemResponse item(long id, String sku, String name, String unit) {
        return new ItemResponse(id, sku, name, List.of("브레이크"), null, unit, 10, 38_500L, true);
    }

    private static UserResponse actor(long id) {
        return new UserResponse(id, "처리자" + id, "BR00" + id);
    }

    private void givenWorkOrders(FieldOutboundWorkOrderQueryDto... workOrders) {
        given(stockMovementRepository.summarizeFieldOutboundWorkOrders(20L, LAST_7_DAYS_START, TOMORROW_START))
                .willReturn(List.of(workOrders));
    }

    private void givenMovements(Instant from, List<StockMovement> movements) {
        given(stockMovementRepository.findFieldOutbounds(20L, from, TOMORROW_START, 101)).willReturn(movements);
    }

    @Nested
    @DisplayName("KPI와 요약")
    class KpiAndSummary {

        // 오늘 00:00 정각은 오늘, 1초 전은 어제다.
        private final FieldOutboundWorkOrderQueryDto todayRepair =
                workOrder("WO-2026-0003", FieldOutboundReason.REPAIR, TODAY_START, 3, 3_000);
        private final FieldOutboundWorkOrderQueryDto todayOther =
                workOrder("WO-2026-0004", FieldOutboundReason.OTHER, TODAY_START.plusSeconds(3600), 2, 1_000);
        private final FieldOutboundWorkOrderQueryDto yesterdayInspection =
                workOrder("WO-2026-0002", FieldOutboundReason.INSPECTION, TODAY_START.minusSeconds(1), 5, 5_000);
        private final FieldOutboundWorkOrderQueryDto firstDayRepair =
                workOrder("WO-2026-0001", FieldOutboundReason.REPAIR, LAST_7_DAYS_START, 1, 500);

        @BeforeEach
        void setUp() {
            givenWorkOrders(firstDayRepair, yesterdayInspection, todayRepair, todayOther);
        }

        @Test
        @DisplayName("TODAY는 오늘 작업 번호만 요약하고, KPI는 오늘과 최근 7일 값을 채운다")
        void today() {
            givenMovements(TODAY_START, List.of());

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.period()).isEqualTo(DashboardPeriod.TODAY);
            assertThat(response.startDate()).isEqualTo(TODAY);
            assertThat(response.endDate()).isEqualTo(TODAY);
            assertThat(response.kpi()).isEqualTo(new FieldOutboundKpiResponse(2, 5, 4));
            assertThat(response.summary().workOrderCount()).isEqualTo(2);
            assertThat(response.summary().totalQuantity()).isEqualTo(5);
            assertThat(response.summary().totalAmount()).isEqualTo(4_000L);
            assertThat(response.summary().reasonCounts()).isEqualTo(Map.of(
                    FieldOutboundReason.REPAIR, 1L, FieldOutboundReason.REPLACEMENT, 0L,
                    FieldOutboundReason.INSPECTION, 0L, FieldOutboundReason.OTHER, 1L));
        }

        @Test
        @DisplayName("LAST_7_DAYS는 오늘 포함 7일의 작업 번호를 요약하고, KPI는 TODAY와 같다")
        void last7Days() {
            givenMovements(LAST_7_DAYS_START, List.of());

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.LAST_7_DAYS,
                    BRANCH_MANAGER);

            assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 12, 8));
            assertThat(response.endDate()).isEqualTo(TODAY);
            assertThat(response.kpi()).isEqualTo(new FieldOutboundKpiResponse(2, 5, 4));
            assertThat(response.summary().workOrderCount()).isEqualTo(4);
            assertThat(response.summary().totalQuantity()).isEqualTo(11);
            assertThat(response.summary().totalAmount()).isEqualTo(9_500L);
            assertThat(response.summary().reasonCounts()).isEqualTo(Map.of(
                    FieldOutboundReason.REPAIR, 2L, FieldOutboundReason.REPLACEMENT, 0L,
                    FieldOutboundReason.INSPECTION, 1L, FieldOutboundReason.OTHER, 1L));
        }

        @Test
        @DisplayName("BRANCH_STAFF는 요약 금액이 null이다")
        void hidesTotalAmountForStaff() {
            givenMovements(TODAY_START, List.of());

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_STAFF);

            assertThat(response.summary().totalAmount()).isNull();
            assertThat(response.summary().workOrderCount()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("이력이 없으면 건수와 수량은 0, 사유별 건수는 네 사유 모두 0, 목록은 비어 있고 Item과 User를 부르지 않는다")
    void returnsZerosWhenEmpty() {
        givenWorkOrders();
        givenMovements(TODAY_START, List.of());

        BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                BRANCH_MANAGER);

        assertThat(response.kpi()).isEqualTo(new FieldOutboundKpiResponse(0, 0, 0));
        assertThat(response.summary().workOrderCount()).isZero();
        assertThat(response.summary().totalQuantity()).isZero();
        assertThat(response.summary().totalAmount()).isZero();
        assertThat(response.summary().reasonCounts()).isEqualTo(Map.of(
                FieldOutboundReason.REPAIR, 0L, FieldOutboundReason.REPLACEMENT, 0L,
                FieldOutboundReason.INSPECTION, 0L, FieldOutboundReason.OTHER, 0L));
        assertThat(response.movements()).isEmpty();
        assertThat(response.hasMore()).isFalse();
        verifyNoInteractions(stockItemReader, stockActorReader);
    }

    @Nested
    @DisplayName("현장 출고 목록")
    class Movements {

        @BeforeEach
        void setUp() {
            givenWorkOrders();
        }

        @Test
        @DisplayName("수량은 양수, 금액은 수량 x 단가이고 부품명, 단위, 처리자를 붙인다")
        void mapsMovement() {
            Instant createdAt = TODAY_START.plusSeconds(7200);
            givenMovements(TODAY_START, List.of(movement(501L, brakePad, "WO-2026-0003", -2, 38_500, 7L, createdAt)));
            given(stockItemReader.readItems(List.of(214L)))
                    .willReturn(Map.of(214L, item(214L, "BRK-PAD", "브레이크 패드", "SET")));
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.movements()).containsExactly(new FieldOutboundMovementResponse(501L, createdAt, 214L,
                    "BRK-PAD", "브레이크 패드", "SET", 2, "REPAIR", null, "WO-2026-0003", 7L, "BR007", "처리자7",
                    77_000L));
            assertThat(response.hasMore()).isFalse();
        }

        @Test
        @DisplayName("BRANCH_STAFF는 행 금액이 null이다")
        void hidesAmountForStaff() {
            givenMovements(TODAY_START, List.of(movement(501L, brakePad, "WO-2026-0003", -2, 38_500, 7L, TODAY_START)));
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_STAFF);

            assertThat(response.movements()).singleElement()
                    .satisfies(movement -> assertThat(movement.amount()).isNull());
        }

        @Test
        @DisplayName("Item에서 찾지 못한 부품은 부품명과 단위가 null이다")
        void leavesUnknownItemNull() {
            givenMovements(TODAY_START, List.of(
                    movement(502L, engineOil, "WO-2026-0004", -1, 9_000, 7L, TODAY_START.plusSeconds(60)),
                    movement(501L, brakePad, "WO-2026-0003", -2, 38_500, 7L, TODAY_START)));
            given(stockItemReader.readItems(List.of(215L, 214L)))
                    .willReturn(Map.of(214L, item(214L, "BRK-PAD", "브레이크 패드", "SET")));
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.movements()).extracting(FieldOutboundMovementResponse::itemSku,
                            FieldOutboundMovementResponse::itemName, FieldOutboundMovementResponse::unit)
                    .containsExactly(
                            tuple("ENG-OIL", null, null),
                            tuple("BRK-PAD", "브레이크 패드", "SET"));
        }

        @Test
        @DisplayName("같은 처리자는 User를 한 번만 부른다")
        void readsEachActorOnce() {
            givenMovements(TODAY_START, List.of(
                    movement(503L, brakePad, "WO-2026-0005", -1, 100, 7L, TODAY_START.plusSeconds(120)),
                    movement(502L, engineOil, "WO-2026-0004", -1, 100, 8L, TODAY_START.plusSeconds(60)),
                    movement(501L, brakePad, "WO-2026-0003", -1, 100, 7L, TODAY_START)));
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));
            given(stockActorReader.readActor(8L)).willReturn(actor(8L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.movements()).extracting(FieldOutboundMovementResponse::actorName)
                    .containsExactly("처리자7", "처리자8", "처리자7");
            verify(stockActorReader, times(1)).readActor(7L);
            verify(stockActorReader, times(1)).readActor(8L);
            verify(stockActorReader, times(2)).readActor(anyLong());
        }

        @Test
        @DisplayName("101건을 읽으면 100건만 내려 주고 hasMore가 true다")
        void trimsToLimitAndFlagsMore() {
            List<StockMovement> fetched = new ArrayList<>();
            for (long id = 601; id >= 501; id--) {
                fetched.add(movement(id, brakePad, "WO-" + id, -1, 100, 7L, TODAY_START.plusSeconds(id)));
            }
            givenMovements(TODAY_START, fetched);
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.movements()).hasSize(100);
            assertThat(response.movements().getFirst().movementId()).isEqualTo(601L);
            assertThat(response.movements().getLast().movementId()).isEqualTo(502L);
            assertThat(response.hasMore()).isTrue();
        }

        @Test
        @DisplayName("100건 이하면 hasMore가 false다")
        void noMoreWithinLimit() {
            List<StockMovement> fetched = new ArrayList<>();
            for (long id = 600; id >= 501; id--) {
                fetched.add(movement(id, brakePad, "WO-" + id, -1, 100, 7L, TODAY_START.plusSeconds(id)));
            }
            givenMovements(TODAY_START, fetched);
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());
            given(stockActorReader.readActor(7L)).willReturn(actor(7L));

            BranchFieldOutboundDashboardResponse response = service.getFieldOutbounds(DashboardPeriod.TODAY,
                    BRANCH_MANAGER);

            assertThat(response.movements()).hasSize(100);
            assertThat(response.hasMore()).isFalse();
        }

        @Test
        @DisplayName("User 조회에 실패하면 USER_SERVICE_UNAVAILABLE을 그대로 전달한다")
        void propagatesUserFailure() {
            givenMovements(TODAY_START, List.of(movement(501L, brakePad, "WO-2026-0003", -1, 100, 7L, TODAY_START)));
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());
            given(stockActorReader.readActor(7L)).willThrow(new StockException(StockErrorCode.USER_SERVICE_UNAVAILABLE));

            Throwable thrown = catchThrowable(() -> service.getFieldOutbounds(DashboardPeriod.TODAY, BRANCH_MANAGER));

            assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                    assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.USER_SERVICE_UNAVAILABLE));
        }
    }

    @Test
    @DisplayName("지점 역할인데 소속 창고 ID가 없으면 BRANCH_WAREHOUSE_NOT_FOUND이고 이력을 조회하지 않는다")
    void rejectsBranchUserWithoutWarehouse() {
        Throwable thrown = catchThrowable(() -> service.getFieldOutbounds(DashboardPeriod.TODAY,
                new AuthenticatedUser(2L, Role.BRANCH_MANAGER, null)));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND));
        verifyNoInteractions(stockMovementRepository, stockItemReader, stockActorReader);
    }

    @Test
    @DisplayName("목록은 선택 기간 시작부터 101건을 요청한다")
    void requestsOneMoreThanLimit() {
        givenWorkOrders();
        given(stockMovementRepository.findFieldOutbounds(eq(20L), eq(LAST_7_DAYS_START), eq(TOMORROW_START), anyInt()))
                .willReturn(List.of());

        service.getFieldOutbounds(DashboardPeriod.LAST_7_DAYS, BRANCH_MANAGER);

        verify(stockMovementRepository).findFieldOutbounds(20L, LAST_7_DAYS_START, TOMORROW_START, 101);
    }
}
