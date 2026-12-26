package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stockWithId;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.withId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockSearchRequest;
import com.preber.erpinventory.stock.api.dto.request.CurrentStockSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.CurrentStockResponse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.util.Optional;
import com.preber.erpinventory.stock.api.dto.response.ItemStockResponse;
import com.preber.erpinventory.stock.api.dto.response.StockOverviewResponse;
import com.preber.erpinventory.stock.api.dto.response.StockQuantityInternalResponse;
import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import com.preber.erpinventory.stock.application.detail.ItemStockReader;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.application.count.StockCounter;
import com.preber.erpinventory.stock.application.overview.StockOverviewReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.domain.repository.StockSummaryQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockOverviewQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockSortField;
import com.preber.erpinventory.stock.domain.repository.StockStatusFilter;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final AuthenticatedUser BRANCH_MANAGER = new AuthenticatedUser(2L, Role.BRANCH_MANAGER, 20L);
    // 2026-12-14 10:00 (서울)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T01:00:00Z"), ZoneOffset.UTC);

    private static final StockSearchCondition UNFILTERED = new StockSearchCondition(null, null, null, null);
    private static final StockSummaryQueryDto ROW =
            new StockSummaryQueryDto(101L, 10L, "OIL", "엔진오일", 20L, "강남지점", 10, 5, null);

    @Mock
    private StockRepository stockRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private StockItemReader stockItemReader;

    @Mock
    private WarehouseRepository warehouseRepository;

    private AnnotationConfigApplicationContext cachingContext;
    private StockService stockService;

    // 캐시 애너테이션은 스프링 프록시에서만 동작하므로 캐시를 쓰는 두 빈은 컨텍스트에서 꺼낸다.
    @BeforeEach
    void setUp() {
        cachingContext = new AnnotationConfigApplicationContext();
        cachingContext.register(CachingTestConfig.class);
        cachingContext.registerBean(StockCounter.class, () -> new StockCounter(stockRepository));
        cachingContext.registerBean(StockOverviewReader.class,
                () -> new StockOverviewReader(stockRepository, stockMovementRepository, CLOCK));
        cachingContext.refresh();
        stockService = new StockService(stockRepository, stockItemReader, warehouseRepository,
                cachingContext.getBean(StockOverviewReader.class),
                new ItemStockReader(stockRepository, stockMovementRepository), cachingContext.getBean(StockCounter.class));
    }

    @AfterEach
    void tearDown() {
        cachingContext.close();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableCaching
    static class CachingTestConfig {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(StockOverviewReader.CACHE_NAME, StockCounter.CACHE_NAME);
        }
    }

    private static ItemResponse item(long id, String sku, String name, long safetyQuantity, boolean active) {
        return new ItemResponse(id, sku, name, List.of("엔진", "오일"), null, "EA", safetyQuantity, null, active);
    }

    private static StockSearchRequest search(String keyword, StockStatus status, Integer page, Integer size,
                                             String sort) {
        return new StockSearchRequest(keyword, null, status, page, size, sort);
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("재고 목록 조회")
    class GetStocks {

        @Test
        @DisplayName("공백을 정리한 검색어, 범위 창고, 상태를 DB 조건으로 넘기고 페이지 행과 전체 건수로 목록을 반환한다")
        void searchesSnapshotPage() {
            StockSearchCondition condition = new StockSearchCondition(20L, List.of(20L), "oil", StockStatusFilter.LOW);
            SortSpec<StockSortField> sort = new SortSpec<>(StockSortField.ITEM_NAME, Sort.Direction.ASC);
            PageRequest page = PageRequest.of(1, 2);
            StockSummaryQueryDto row = new StockSummaryQueryDto(101L, 10L, "OIL", "엔진오일", 20L, "강남지점", 0, 50, null);
            given(stockRepository.search(condition, sort, page)).willReturn(List.of(row));

            PageResponse<StockSummaryResponse> response = stockService.getStocks(
                    new StockSearchRequest(" OIL ", List.of(20L), StockStatus.LOW, 1, 2, null), BRANCH_MANAGER);

            assertThat(response.getContent()).containsExactly(StockSummaryResponse.of(row));
            assertThat(response.getContent().getFirst().status()).isEqualTo(StockStatus.OUT_OF_STOCK);
            assertThat(response.getTotalElements()).isEqualTo(3);
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("조건 없는 전사 목록의 전체 건수는 정렬과 페이지가 달라도 한 번만 센다")
        void cachesUnfilteredCompanyWideCount() {
            given(stockRepository.search(any(), any(), any())).willReturn(List.of(ROW));
            given(stockRepository.countMatching(UNFILTERED)).willReturn(50L);

            assertThat(stockService.getStocks(search(null, null, 0, 1, null), ADMIN).getTotalElements()).isEqualTo(50);
            assertThat(stockService.getStocks(search(" ", null, 3, 1, "itemSku,desc"), ADMIN).getTotalElements())
                    .isEqualTo(50);

            verify(stockRepository, times(1)).countMatching(UNFILTERED);
        }

        static Stream<Arguments> filteredRequests() {
            return Stream.of(
                    Arguments.of("검색어", search("oil", null, 0, 1, null), ADMIN),
                    Arguments.of("상태", search(null, StockStatus.LOW, 0, 1, null), ADMIN),
                    Arguments.of("창고", new StockSearchRequest(null, List.of(1L), null, 0, 1, null), ADMIN),
                    Arguments.of("지점 역할", search(null, null, 0, 1, null), BRANCH_MANAGER));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("filteredRequests")
        @DisplayName("필터가 있거나 지점 범위이면 전체 건수를 캐시하지 않고 매번 센다")
        void countsFilteredEveryTime(String name, StockSearchRequest request, AuthenticatedUser user) {
            given(stockRepository.search(any(), any(), any())).willReturn(List.of(ROW));
            given(stockRepository.countMatching(any())).willReturn(5L, 6L);

            assertThat(stockService.getStocks(request, user).getTotalElements()).isEqualTo(5);
            assertThat(stockService.getStocks(request, user).getTotalElements()).isEqualTo(6);
        }

        @Test
        @DisplayName("범위를 벗어난 페이지는 캐시한 건수 대신 다시 센 건수로 마지막 페이지를 알려 준다")
        void recountsWhenPageIsOutOfRange() {
            given(stockRepository.search(any(), any(), eq(PageRequest.of(0, 1)))).willReturn(List.of(ROW));
            given(stockRepository.search(any(), any(), eq(PageRequest.of(49, 1)))).willReturn(List.of());
            given(stockRepository.countMatching(UNFILTERED)).willReturn(50L, 40L);
            stockService.getStocks(search(null, null, 0, 1, null), ADMIN);

            PageResponse<StockSummaryResponse> response =
                    stockService.getStocks(search(null, null, 49, 1, null), ADMIN);

            assertThat(response.getContent()).isEmpty();
            assertThat(response.getTotalPages()).isEqualTo(40);
        }

        @Test
        @DisplayName("지점 역할이 소속 외 창고를 지정하면 WAREHOUSE_NOT_FOUND이고 재고를 조회하지 않는다")
        void rejectsForeignWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(
                    new StockSearchRequest(null, List.of(20L, 21L), null, null, null, null), BRANCH_MANAGER));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verifyNoInteractions(stockRepository, stockItemReader);
        }

        @Test
        @DisplayName("소속 창고 ID가 없는 지점 역할은 BRANCH_WAREHOUSE_NOT_FOUND이고 전사 조회로 대신하지 않는다")
        void rejectsBranchUserWithoutWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(search(null, null, null, null, null),
                    new AuthenticatedUser(3L, Role.BRANCH_STAFF, null)));

            assertThat(thrown).isInstanceOf(WarehouseException.class);
            assertErrorCode(thrown, WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
            verifyNoInteractions(stockRepository);
        }

        @Test
        @DisplayName("허용하지 않는 정렬이면 SORT_NOT_ALLOWED이고 재고를 조회하지 않는다")
        void rejectsUnknownSort() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(search(null, null, null, null, "unit,asc"),
                    ADMIN));

            assertThat(thrown).isInstanceOfSatisfying(CommonException.class,
                    exception -> assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.SORT_NOT_ALLOWED));
            verifyNoInteractions(stockRepository);
        }
    }

    @Test
    @DisplayName("현황은 DB의 재고 집계와 오늘 포함 최근 7일 조정 건수를 사용하고 Item을 호출하지 않는다")
    void getOverview() {
        given(stockRepository.aggregateActiveWarehouseStocks(20L)).willReturn(new StockOverviewQueryDto(4, 3, 2));
        StockMovementSearchCondition adjustmentCondition = new StockMovementSearchCondition(
                20L, null, null, null, Set.of(StockMovementResponseType.ADJUST),
                Instant.parse("2026-12-07T15:00:00Z"), Instant.parse("2026-12-14T15:00:00Z"));
        given(stockMovementRepository.countMatching(adjustmentCondition)).willReturn(3L);

        assertThat(stockService.getOverview(BRANCH_MANAGER)).isEqualTo(new StockOverviewResponse(4, 3, 2, 3));
        verifyNoInteractions(stockItemReader);
    }

    @Test
    @DisplayName("전사 현황은 다시 집계하지 않고, 지점 현황은 캐시하지 않고 소속 창고로 매번 집계한다")
    void cachesOnlyCompanyWideOverview() {
        given(stockRepository.aggregateActiveWarehouseStocks(null)).willReturn(new StockOverviewQueryDto(40, 30, 20));
        given(stockRepository.aggregateActiveWarehouseStocks(20L)).willReturn(new StockOverviewQueryDto(4, 3, 2));

        for (int i = 0; i < 2; i++) {
            assertThat(stockService.getOverview(ADMIN)).isEqualTo(new StockOverviewResponse(40, 30, 20, 0));
            assertThat(stockService.getOverview(BRANCH_MANAGER)).isEqualTo(new StockOverviewResponse(4, 3, 2, 0));
        }

        verify(stockRepository, times(1)).aggregateActiveWarehouseStocks(null);
        verify(stockRepository, times(2)).aggregateActiveWarehouseStocks(20L);
    }

    @Nested
    @DisplayName("부품별 재고 상세 조회")
    class GetItemStock {

        private final Warehouse seoul = hqWithId(1L, "WH-HQ-001", "서울 창고");

        @Test
        @DisplayName("부품 정보, 범위 창고의 재고와 합계, 최근 이력 5건을 조합한다")
        void composesDetail() {
            Stock first = stockWithId(101L, seoul, 214L, "ENG-OIL", 245, 0, 1);
            Stock second = stockWithId(102L, hqWithId(2L, "WH-HQ-002", "부산 창고"), 214L, "ENG-OIL", 5, 0, 1);
            given(stockItemReader.readItem(214L)).willReturn(item(214, "ENG-OIL", "엔진오일", 50, false));
            given(stockRepository.findActiveWarehouseStocksOfItem(214L, null)).willReturn(List.of(first, second));
            given(stockMovementRepository.findRecentOfItem(214L, null, 5)).willReturn(List.of(withId(
                    movement(first, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 50), 501L,
                    Instant.parse("2026-12-07T01:30:00Z"))));

            ItemStockResponse detail = stockService.getItemStock(214L, ADMIN);

            assertThat(detail.itemActive()).isFalse();
            assertThat(detail.categoryPath()).containsExactly("엔진", "오일");
            assertThat(detail.totalCurrentQuantity()).isEqualTo(250);
            assertThat(detail.totalSafetyQuantity()).isEqualTo(100);
            assertThat(detail.warehouses()).extracting(warehouse -> warehouse.status())
                    .containsExactly(StockStatus.OVERSTOCK, StockStatus.LOW);
            assertThat(detail.recentMovements()).singleElement().satisfies(recent -> {
                assertThat(recent.id()).isEqualTo(501L);
                assertThat(recent.warehouseName()).isEqualTo("서울 창고");
                assertThat(recent.movementType()).isEqualTo(StockMovementResponseType.ADJUST);
            });
        }

        @Test
        @DisplayName("재고 행이 없으면 빈 배열과 합계 0이다")
        void returnsEmptyWhenNoStock() {
            given(stockItemReader.readItem(214L)).willReturn(item(214, "ENG-OIL", "엔진오일", 50, true));
            given(stockRepository.findActiveWarehouseStocksOfItem(214L, 20L)).willReturn(List.of());
            given(stockMovementRepository.findRecentOfItem(214L, 20L, 5)).willReturn(List.of());

            ItemStockResponse detail = stockService.getItemStock(214L, BRANCH_MANAGER);

            assertThat(detail.warehouses()).isEmpty();
            assertThat(detail.recentMovements()).isEmpty();
            assertThat(detail.totalCurrentQuantity()).isZero();
            assertThat(detail.totalSafetyQuantity()).isZero();
        }

        @Test
        @DisplayName("부품이 없으면 STOCK_ITEM_NOT_FOUND이고 재고를 조회하지 않는다")
        void rejectsMissingItem() {
            given(stockItemReader.readItem(214L)).willThrow(new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND));

            Throwable thrown = catchThrowable(() -> stockService.getItemStock(214L, ADMIN));

            assertErrorCode(thrown, StockErrorCode.STOCK_ITEM_NOT_FOUND);
            verify(stockRepository, never()).findActiveWarehouseStocksOfItem(any(), any());
        }
    }

    @Nested
    @DisplayName("부품, 창고 현재고 조회")
    class GetCurrentStock {

        private final Warehouse gangnam = hqWithId(20L, "WH-BR-001", "강남지점");

        @Test
        @DisplayName("재고 행이 있으면 현재고와 버전을 반환하고 Item은 호출하지 않는다")
        void returnsQuantityAndVersion() {
            given(warehouseRepository.existsById(20L)).willReturn(true);
            given(stockRepository.findByWarehouse_IdAndItemId(20L, 214L))
                    .willReturn(Optional.of(stockWithId(101L, gangnam, 214L, "ENG-OIL", 195, 30, 3)));

            CurrentStockResponse response = stockService.getCurrentStock(new CurrentStockSearchRequest(214L, 20L),
                    BRANCH_MANAGER);

            assertThat(response).isEqualTo(new CurrentStockResponse(195, 3L));
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("재고 행이 없으면 현재고 0, 버전 null이다")
        void returnsNoStock() {
            given(warehouseRepository.existsById(1L)).willReturn(true);
            given(stockRepository.findByWarehouse_IdAndItemId(1L, 214L)).willReturn(Optional.empty());

            assertThat(stockService.getCurrentStock(new CurrentStockSearchRequest(214L, 1L), ADMIN))
                    .isEqualTo(new CurrentStockResponse(0, null));
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND다")
        void rejectsMissingWarehouse() {
            given(warehouseRepository.existsById(999L)).willReturn(false);

            Throwable thrown = catchThrowable(() -> stockService.getCurrentStock(
                    new CurrentStockSearchRequest(214L, 999L), ADMIN));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verify(stockRepository, never()).findByWarehouse_IdAndItemId(any(), any());
        }

        @Test
        @DisplayName("지점 역할이 소속 외 창고를 지정하면 창고 존재 여부와 관계없이 WAREHOUSE_NOT_FOUND다")
        void rejectsForeignWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getCurrentStock(
                    new CurrentStockSearchRequest(214L, 1L), BRANCH_MANAGER));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verifyNoInteractions(warehouseRepository);
        }

        @Test
        @DisplayName("소속 창고 ID가 없는 지점 역할은 BRANCH_WAREHOUSE_NOT_FOUND다")
        void rejectsBranchUserWithoutWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getCurrentStock(
                    new CurrentStockSearchRequest(214L, 1L), new AuthenticatedUser(3L, Role.BRANCH_STAFF, null)));

            assertErrorCode(thrown, WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("창고 부품 재고 일괄 조회")
    class GetStockQuantities {

        private final Warehouse seoul = hqWithId(1L, "WH-HQ-001", "서울 창고");

        @Test
        @DisplayName("재고 행이 없는 부품은 현재고 0으로 요청 순서대로 반환한다")
        void returnsZeroForItemsWithoutStockRow() {
            given(warehouseRepository.existsById(1L)).willReturn(true);
            given(stockRepository.findAllByWarehouse_IdAndItemIdIn(eq(1L), anyCollection()))
                    .willReturn(List.of(stockWithId(101L, seoul, 214L, "ENG-OIL", 12, 0, 1)));

            List<StockQuantityInternalResponse> response = stockService.getStockQuantities(1L, List.of(214L, 215L));

            assertThat(response).containsExactly(
                    new StockQuantityInternalResponse(214L, 12), new StockQuantityInternalResponse(215L, 0));
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("중복된 부품 ID는 처음 나온 순서로 한 번만 반환한다")
        void returnsDuplicateIdOnce() {
            given(warehouseRepository.existsById(1L)).willReturn(true);
            given(stockRepository.findAllByWarehouse_IdAndItemIdIn(eq(1L), anyCollection()))
                    .willReturn(List.of(stockWithId(101L, seoul, 214L, "ENG-OIL", 12, 0, 1)));

            List<StockQuantityInternalResponse> response =
                    stockService.getStockQuantities(1L, List.of(215L, 214L, 215L));

            assertThat(response).containsExactly(
                    new StockQuantityInternalResponse(215L, 0), new StockQuantityInternalResponse(214L, 12));
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND다")
        void rejectsMissingWarehouse() {
            given(warehouseRepository.existsById(999L)).willReturn(false);

            Throwable thrown = catchThrowable(() -> stockService.getStockQuantities(999L, List.of(214L)));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verify(stockRepository, never()).findAllByWarehouse_IdAndItemIdIn(any(), any());
        }

        @Test
        @DisplayName("조회만 하므로 재고 행을 만들거나 저장하지 않는다")
        void doesNotCreateStockRows() {
            given(warehouseRepository.existsById(1L)).willReturn(true);
            given(stockRepository.findAllByWarehouse_IdAndItemIdIn(eq(1L), anyCollection())).willReturn(List.of());

            stockService.getStockQuantities(1L, List.of(214L));

            verify(stockRepository, never()).save(any());
        }
    }
}
