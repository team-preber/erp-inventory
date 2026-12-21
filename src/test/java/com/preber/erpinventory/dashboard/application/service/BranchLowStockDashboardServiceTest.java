package com.preber.erpinventory.dashboard.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.dashboard.api.dto.response.BranchLowStockDashboardResponse;
import com.preber.erpinventory.dashboard.api.dto.response.LowStockItemResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.repository.ItemOutboundQuantityQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
class BranchLowStockDashboardServiceTest {

    private static final AuthenticatedUser BRANCH_STAFF = new AuthenticatedUser(3L, Role.BRANCH_STAFF, 20L);
    // 2026-12-14 10:00 (서울)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T01:00:00Z"), ZoneOffset.UTC);
    // 2026-12-08 00:00 (서울), 오늘 포함 최근 7일의 시작
    private static final Instant LAST_7_DAYS_START = Instant.parse("2026-12-07T15:00:00Z");
    // 2026-12-15 00:00 (서울)
    private static final Instant TOMORROW_START = Instant.parse("2026-12-14T15:00:00Z");

    @Mock
    private StockRepository stockRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private StockItemReader stockItemReader;

    private BranchLowStockDashboardService service;

    @BeforeEach
    void setUp() {
        service = new BranchLowStockDashboardService(stockRepository, stockMovementRepository, stockItemReader, CLOCK);
    }

    private static StockQueryDto row(long stockId, long itemId, long currentQuantity) {
        return new StockQueryDto(stockId, itemId, "SKU-" + itemId, 20L, "강남지점", currentQuantity, null);
    }

    private static ItemResponse item(long id, long safetyQuantity) {
        return new ItemResponse(id, "SKU-" + id, "부품" + id, List.of("엔진"), null, "EA", safetyQuantity, 1_000L, true);
    }

    private void givenRows(List<StockQueryDto> rows, Map<Long, ItemResponse> items) {
        given(stockRepository.findActiveWarehouseRows(20L, null)).willReturn(rows);
        given(stockItemReader.readItems(rows.stream().map(StockQueryDto::itemId).toList())).willReturn(items);
    }

    @Nested
    @DisplayName("부족 재고 판정과 정렬")
    class LowStocks {

        private BranchLowStockDashboardResponse response;

        // 상태, 비율, 재고 ID 동률, 안전재고 0, Item 못 찾음을 한 창고에 섞는다. 108, 109는 Item에 없다.
        @BeforeEach
        void setUp() {
            givenRows(List.of(
                            row(12L, 102L, 5),
                            row(19L, 110L, 0),
                            row(11L, 101L, 0),
                            row(14L, 104L, 10),
                            row(15L, 105L, 30),
                            row(16L, 106L, 0),
                            row(13L, 103L, 1),
                            row(10L, 107L, 2),
                            row(18L, 109L, 0),
                            row(17L, 108L, 3)),
                    Map.of(
                            101L, item(101L, 20),
                            102L, item(102L, 10),
                            103L, item(103L, 10),
                            104L, item(104L, 10),
                            105L, item(105L, 10),
                            106L, item(106L, 0),
                            107L, item(107L, 4),
                            110L, item(110L, 5)));
            given(stockMovementRepository.sumFieldOutboundQuantitiesByItem(20L, LAST_7_DAYS_START, TOMORROW_START))
                    .willReturn(List.of(
                            new ItemOutboundQuantityQueryDto(101L, 6),
                            new ItemOutboundQuantityQueryDto(102L, 3),
                            new ItemOutboundQuantityQueryDto(104L, 9)));

            response = service.getLowStocks(BRANCH_STAFF);
        }

        @Test
        @DisplayName("현재고가 안전재고 미만인 행만 넣는다. 안전재고가 있는 무재고는 OUT_OF_STOCK으로 들어가고 NORMAL, OVERSTOCK은 뺀다")
        void includesOnlyShortage() {
            assertThat(response.items()).extracting(LowStockItemResponse::stockId, LowStockItemResponse::status)
                    .containsExactlyInAnyOrder(
                            tuple(11L, StockStatus.OUT_OF_STOCK),
                            tuple(19L, StockStatus.OUT_OF_STOCK),
                            tuple(13L, StockStatus.LOW),
                            tuple(10L, StockStatus.LOW),
                            tuple(12L, StockStatus.LOW));
        }

        @Test
        @DisplayName("안전재고 0이고 현재고 0인 행은 부족과 무재고 집계, 목록에서 모두 빠진다")
        void excludesZeroSafetyOutOfStock() {
            assertThat(response.items()).extracting(LowStockItemResponse::stockId).doesNotContain(16L);
            assertThat(response.lowStockCount()).isEqualTo(response.items().size());
            assertThat(response.outOfStockCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("lowStockCount는 무재고를 포함한 부족 행 수, outOfStockCount는 그중 무재고 행 수다")
        void counts() {
            assertThat(response.lowStockCount()).isEqualTo(5);
            assertThat(response.outOfStockCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("무재고 먼저, 같은 상태는 현재고/안전재고 비율 오름차순, 동률은 재고 ID 오름차순이다")
        void sortsByShortagePriority() {
            assertThat(response.items()).extracting(LowStockItemResponse::stockId)
                    .containsExactly(11L, 19L, 13L, 10L, 12L);
        }

        @Test
        @DisplayName("Item에서 찾지 못한 부품은 안전재고 0으로 보므로 무재고여도 부족 재고에 들지 않는다")
        void excludesUnknownItem() {
            assertThat(response.items()).extracting(LowStockItemResponse::itemId).doesNotContain(108L, 109L);
        }

        @Test
        @DisplayName("최근 7일 현장 출고 수량을 부품별로 붙이고 이력이 없는 부품은 0이다")
        void fillsLast7DaysOutboundQuantity() {
            assertThat(response.items()).extracting(LowStockItemResponse::itemId,
                            LowStockItemResponse::last7DaysOutboundQuantity)
                    .containsExactly(
                            tuple(101L, 6L), tuple(110L, 0L),
                            tuple(103L, 0L), tuple(107L, 0L), tuple(102L, 3L));
        }

        @Test
        @DisplayName("부품명, 단위, 현재고, 안전재고를 응답에 담는다")
        void mapsItem() {
            assertThat(response.items().getFirst()).isEqualTo(new LowStockItemResponse(11L, 101L, "SKU-101",
                    "부품101", "EA", 0, 20, StockStatus.OUT_OF_STOCK, 6));
        }
    }

    @Test
    @DisplayName("안전재고 0인 무재고 행만 있으면 부족 수와 무재고 수 모두 0이고 목록은 비어 있다")
    void excludesZeroSafetyOutOfStockFromCounts() {
        givenRows(List.of(row(16L, 106L, 0)), Map.of(106L, item(106L, 0)));

        BranchLowStockDashboardResponse response = service.getLowStocks(BRANCH_STAFF);

        assertThat(response).isEqualTo(new BranchLowStockDashboardResponse(0, 0, List.of()));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    @DisplayName("부족 재고가 없으면 0과 빈 목록이며 현장 출고 수량은 조회하지 않는다")
    void returnsEmptyWithoutLowStock() {
        givenRows(List.of(row(14L, 104L, 10)), Map.of(104L, item(104L, 10)));

        BranchLowStockDashboardResponse response = service.getLowStocks(BRANCH_STAFF);

        assertThat(response).isEqualTo(new BranchLowStockDashboardResponse(0, 0, List.of()));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    @DisplayName("재고 행이 없으면(비활성 창고 포함) 0과 빈 목록이다")
    void returnsEmptyWithoutRows() {
        givenRows(List.of(), Map.of());

        BranchLowStockDashboardResponse response = service.getLowStocks(BRANCH_STAFF);

        assertThat(response).isEqualTo(new BranchLowStockDashboardResponse(0, 0, List.of()));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    @DisplayName("Item 조회에 실패하면 ITEM_SERVICE_UNAVAILABLE을 그대로 전달한다")
    void propagatesItemFailure() {
        given(stockRepository.findActiveWarehouseRows(20L, null)).willReturn(List.of(row(11L, 101L, 0)));
        given(stockItemReader.readItems(anyCollection()))
                .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));

        Throwable thrown = catchThrowable(() -> service.getLowStocks(BRANCH_STAFF));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    @DisplayName("지점 역할인데 소속 창고 ID가 없으면 BRANCH_WAREHOUSE_NOT_FOUND이고 재고를 조회하지 않는다")
    void rejectsBranchUserWithoutWarehouse() {
        Throwable thrown = catchThrowable(() -> service.getLowStocks(
                new AuthenticatedUser(2L, Role.BRANCH_MANAGER, null)));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND));
        verifyNoInteractions(stockRepository, stockMovementRepository, stockItemReader);
    }
}
