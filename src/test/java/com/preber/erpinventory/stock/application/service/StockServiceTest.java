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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
import com.preber.erpcommon.web.response.PageResponse;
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
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockMovementSearchCondition;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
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
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(1L, Role.ADMIN, null);
    private static final AuthenticatedUser BRANCH_MANAGER = new AuthenticatedUser(2L, Role.BRANCH_MANAGER, 20L);
    // 2026-12-14 10:00 (서울)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T01:00:00Z"), ZoneOffset.UTC);

    @Mock
    private StockRepository stockRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private StockItemReader stockItemReader;

    @Mock
    private WarehouseRepository warehouseRepository;

    private StockService stockService;

    @BeforeEach
    void setUp() {
        stockService = new StockService(stockRepository, stockMovementRepository, stockItemReader, warehouseRepository, CLOCK);
    }

    private static ItemResponse item(long id, String sku, String name, long safetyQuantity, boolean active) {
        return new ItemResponse(id, sku, name, List.of("엔진", "오일"), null, "EA", safetyQuantity, null, active);
    }

    private static StockQueryDto row(long id, long itemId, String sku, long warehouseId, String warehouseName,
                                    long currentQuantity, Instant lastAdjustedAt) {
        return new StockQueryDto(id, itemId, sku, warehouseId, warehouseName, currentQuantity, lastAdjustedAt);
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

        private final List<StockQueryDto> rows = List.of(
                row(4, 10, "ENG-OIL-01", 2, "부산 창고", 50, Instant.parse("2026-12-03T00:00:00Z")),
                row(2, 11, "BRK-PAD-01", 1, "서울 창고", 30, Instant.parse("2026-12-01T00:00:00Z")),
                row(1, 10, "ENG-OIL-01", 1, "서울 창고", 0, null),
                row(5, 99, "OLD-PART-99", 2, "부산 창고", 5, null),
                row(3, 12, "FLT-AIR-01", 1, "서울 창고", 300, Instant.parse("2026-12-03T00:00:00Z")));
        private final Map<Long, ItemResponse> items = Map.of(
                10L, item(10, "ENG-OIL-01", "엔진오일", 50, true),
                11L, item(11, "BRK-PAD-01", "브레이크 패드", 40, true),
                12L, item(12, "FLT-AIR-01", "에어필터", 100, false));

        private PageResponse<StockSummaryResponse> getStocks(StockSearchRequest request) {
            given(stockRepository.findActiveWarehouseRows(null, null)).willReturn(rows);
            given(stockItemReader.readItems(anyCollection())).willReturn(items);
            return stockService.getStocks(request, ADMIN);
        }

        @Test
        @DisplayName("Item의 안전재고로 상태를 계산하고 부품명 오름차순으로 정렬하며 Item에서 찾지 못한 부품은 이름 없이 마지막이다")
        void composesItemsAndSortsByNameByDefault() {
            PageResponse<StockSummaryResponse> page = getStocks(search(null, null, null, null, null));

            assertThat(page.getContent()).extracting(StockSummaryResponse::id).containsExactly(2L, 3L, 1L, 4L, 5L);
            StockSummaryResponse unknown = page.getContent().get(4);
            assertThat(unknown.itemName()).isNull();
            assertThat(unknown.safetyQuantity()).isZero();
            assertThat(unknown.status()).isEqualTo(StockStatus.NORMAL);
            assertThat(page.getContent()).extracting(StockSummaryResponse::status).containsExactly(
                    StockStatus.LOW, StockStatus.OVERSTOCK, StockStatus.OUT_OF_STOCK, StockStatus.NORMAL,
                    StockStatus.NORMAL);
            assertThat(page.getTotalElements()).isEqualTo(5);
        }

        @Test
        @DisplayName("검색어는 부품 코드나 부품명 부분 일치로, 대소문자를 무시하고 상태 조건과 함께 거른다")
        void filtersByKeywordAndStatus() {
            assertThat(getStocks(search("eng-oil", null, null, null, null)).getContent())
                    .extracting(StockSummaryResponse::id).containsExactlyInAnyOrder(1L, 4L);
        }

        @Test
        @DisplayName("상태 조건은 계산한 상태로 거른다")
        void filtersByStatus() {
            assertThat(getStocks(search("오일", StockStatus.OUT_OF_STOCK, null, null, null)).getContent())
                    .extracting(StockSummaryResponse::id).containsExactly(1L);
        }

        @Test
        @DisplayName("부족 조건은 현재고가 안전재고 미만인 무재고도 함께 돌려주고 상태는 각각 부족과 없음이다")
        void lowStatusFilterIncludesOutOfStock() {
            PageResponse<StockSummaryResponse> page = getStocks(search(null, StockStatus.LOW, null, null, null));

            assertThat(page.getContent()).extracting(StockSummaryResponse::id).containsExactly(2L, 1L);
            assertThat(page.getContent()).extracting(StockSummaryResponse::status)
                    .containsExactly(StockStatus.LOW, StockStatus.OUT_OF_STOCK);
        }

        @Test
        @DisplayName("부족 조건은 안전재고가 0인 무재고를 돌려주지 않는다")
        void lowStatusFilterExcludesOutOfStockWithoutSafetyQuantity() {
            given(stockRepository.findActiveWarehouseRows(null, null)).willReturn(List.of(
                    row(1, 10, "ENG-OIL-01", 1, "서울 창고", 0, null),
                    row(2, 13, "NO-SAFETY-01", 1, "서울 창고", 0, null)));
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of(
                    10L, item(10, "ENG-OIL-01", "엔진오일", 50, true),
                    13L, item(13, "NO-SAFETY-01", "안전재고 없음", 0, true)));

            PageResponse<StockSummaryResponse> page = stockService.getStocks(
                    search(null, StockStatus.LOW, null, null, null), ADMIN);

            assertThat(page.getContent()).extracting(StockSummaryResponse::id).containsExactly(1L);
        }

        static Stream<Arguments> sortCases() {
            return Stream.of(
                    Arguments.of("itemSku,asc", List.of(2L, 1L, 4L, 3L, 5L)),
                    Arguments.of("itemSku,desc", List.of(5L, 3L, 1L, 4L, 2L)),
                    Arguments.of("itemName,asc", List.of(2L, 3L, 1L, 4L, 5L)),
                    Arguments.of("itemName,desc", List.of(1L, 4L, 3L, 2L, 5L)),
                    Arguments.of("warehouseName,asc", List.of(4L, 5L, 1L, 2L, 3L)),
                    Arguments.of("warehouseName,desc", List.of(1L, 2L, 3L, 4L, 5L)),
                    Arguments.of("currentQuantity,asc", List.of(1L, 5L, 2L, 4L, 3L)),
                    Arguments.of("currentQuantity,desc", List.of(3L, 4L, 2L, 5L, 1L)),
                    Arguments.of("safetyQuantity,asc", List.of(5L, 2L, 1L, 4L, 3L)),
                    Arguments.of("safetyQuantity,desc", List.of(3L, 1L, 4L, 2L, 5L)),
                    Arguments.of("status,asc", List.of(1L, 2L, 4L, 5L, 3L)),
                    Arguments.of("status,desc", List.of(3L, 4L, 5L, 2L, 1L)),
                    Arguments.of("lastAdjustedAt,asc", List.of(2L, 3L, 4L, 1L, 5L)),
                    Arguments.of("lastAdjustedAt,desc", List.of(4L, 3L, 2L, 5L, 1L)),
                    Arguments.of("shortagePriority,asc", List.of(1L, 2L, 4L, 5L, 3L)),
                    Arguments.of("shortagePriority,desc", List.of(3L, 5L, 4L, 2L, 1L)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("허용된 정렬 필드의 양방향 순서와 동률 및 누락 값의 순서를 적용한다")
        void sortsByRequestedFieldAndDirection(String sort, List<Long> expectedIds) {
            PageResponse<StockSummaryResponse> result = getStocks(search(null, null, null, null, sort));

            assertThat(result.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactlyElementsOf(expectedIds);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("정렬한 결과에서 첫 번째 페이지를 반환한다")
        void returnsFirstPageAfterSorting(String sort, List<Long> expectedIds) {
            PageResponse<StockSummaryResponse> page = getStocks(search(null, null, 0, 2, sort));

            assertThat(page.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactlyElementsOf(expectedIds.subList(0, 2));
            assertThat(page.getPage()).isZero();
            assertThat(page.getSize()).isEqualTo(2);
            assertThat(page.getTotalElements()).isEqualTo(5);
            assertThat(page.getTotalPages()).isEqualTo(3);
            assertThat(page.isHasNext()).isTrue();
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("정렬한 결과에서 두 번째 페이지를 반환한다")
        void returnsSecondPageAfterSorting(String sort, List<Long> expectedIds) {
            PageResponse<StockSummaryResponse> page = getStocks(search(null, null, 1, 2, sort));

            assertThat(page.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactlyElementsOf(expectedIds.subList(2, 4));
            assertThat(page.getPage()).isEqualTo(1);
            assertThat(page.getSize()).isEqualTo(2);
            assertThat(page.getTotalElements()).isEqualTo(5);
            assertThat(page.getTotalPages()).isEqualTo(3);
            assertThat(page.isHasNext()).isTrue();
        }

        // 검색어 "01"은 부품 코드가 -01로 끝나는 행(1, 2, 3, 4)만 남기고 OLD-PART-99(5)를 뺀다.
        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("검색어로 거른 결과를 정렬해 첫 번째와 두 번째 페이지로 나눈다")
        void sortsAndPagesFilteredResult(String sort, List<Long> expectedIds) {
            List<Long> filteredIds = expectedIds.stream().filter(id -> id != 5L).toList();

            PageResponse<StockSummaryResponse> first = getStocks(search("01", null, 0, 2, sort));
            PageResponse<StockSummaryResponse> second = getStocks(search("01", null, 1, 2, sort));

            assertThat(first.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactlyElementsOf(filteredIds.subList(0, 2));
            assertThat(second.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactlyElementsOf(filteredIds.subList(2, 4));
            assertThat(first.getTotalElements()).isEqualTo(4);
            assertThat(first.getTotalPages()).isEqualTo(2);
            assertThat(first.isHasNext()).isTrue();
            assertThat(second.getTotalElements()).isEqualTo(4);
            assertThat(second.isHasNext()).isFalse();
        }

        // 상태 NORMAL은 부산 창고의 엔진오일(4)과 Item에서 찾지 못한 OLD-PART-99(5) 두 행만 남긴다.
        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("상태로 거른 결과를 정렬해 첫 번째와 두 번째 페이지로 나눈다")
        void sortsAndPagesStatusFilteredResult(String sort, List<Long> expectedIds) {
            List<Long> filteredIds = expectedIds.stream().filter(id -> id == 4L || id == 5L).toList();

            PageResponse<StockSummaryResponse> first = getStocks(search(null, StockStatus.NORMAL, 0, 1, sort));
            PageResponse<StockSummaryResponse> second = getStocks(search(null, StockStatus.NORMAL, 1, 1, sort));

            assertThat(first.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactly(filteredIds.get(0));
            assertThat(second.getContent()).extracting(StockSummaryResponse::id)
                    .containsExactly(filteredIds.get(1));
            assertThat(first.getTotalElements()).isEqualTo(2);
            assertThat(first.getTotalPages()).isEqualTo(2);
            assertThat(first.isHasNext()).isTrue();
            assertThat(second.getTotalElements()).isEqualTo(2);
            assertThat(second.isHasNext()).isFalse();
        }

        @Test
        @DisplayName("부족 우선 정렬은 상태 순서 다음 현재고/안전재고 비율 오름차순이고 안전재고 0은 같은 상태의 뒤다")
        void sortsByShortagePriority() {
            List<StockQueryDto> normalRows = List.of(
                    row(1, 10, "A", 1, "서울 창고", 80, null),
                    row(2, 99, "B", 1, "서울 창고", 5, null),
                    row(3, 10, "C", 2, "부산 창고", 60, null));
            given(stockRepository.findActiveWarehouseRows(null, null)).willReturn(normalRows);
            given(stockItemReader.readItems(anyCollection())).willReturn(items);

            assertThat(stockService.getStocks(search(null, null, null, null, "shortagePriority,asc"), ADMIN)
                    .getContent()).extracting(StockSummaryResponse::id).containsExactly(3L, 1L, 2L);
        }

        @Test
        @DisplayName("상태 필터 적용 후 마지막 페이지에 남은 행과 필터링된 전체 건수를 반환한다")
        void returnsLastPageAfterFiltering() {
            PageResponse<StockSummaryResponse> last = getStocks(search(null, StockStatus.NORMAL, 1, 1,
                    "currentQuantity,asc"));

            assertThat(last.getContent()).extracting(StockSummaryResponse::id).containsExactly(4L);
            assertThat(last.getTotalElements()).isEqualTo(2);
            assertThat(last.getTotalPages()).isEqualTo(2);
            assertThat(last.isHasNext()).isFalse();
        }

        @Test
        @DisplayName("범위 밖 페이지는 빈 목록을 반환하고 전체 건수를 유지한다")
        void returnsEmptyPageOutsideResultRange() {
            PageResponse<StockSummaryResponse> outOfRange = getStocks(search(null, null, 9, 2, null));

            assertThat(outOfRange.getContent()).isEmpty();
            assertThat(outOfRange.getTotalElements()).isEqualTo(5);
            assertThat(outOfRange.getTotalPages()).isEqualTo(3);
            assertThat(outOfRange.isHasNext()).isFalse();
        }

        @Test
        @DisplayName("지점 역할은 소속 창고로 범위를 좁힌다")
        void scopesBranchUser() {
            given(stockRepository.findActiveWarehouseRows(20L, List.of(20L))).willReturn(List.of());
            given(stockItemReader.readItems(anyCollection())).willReturn(Map.of());

            stockService.getStocks(new StockSearchRequest(null, List.of(20L), null, null, null, null), BRANCH_MANAGER);

            verify(stockRepository).findActiveWarehouseRows(20L, List.of(20L));
        }

        @Test
        @DisplayName("지점 역할이 소속 외 창고를 지정하면 WAREHOUSE_NOT_FOUND이고 재고를 조회하지 않는다")
        void rejectsForeignWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(
                    new StockSearchRequest(null, List.of(20L, 21L), null, null, null, null), BRANCH_MANAGER));

            assertErrorCode(thrown, WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
            verify(stockRepository, never()).findActiveWarehouseRows(any(), any());
        }

        @Test
        @DisplayName("소속 창고 ID가 없는 지점 역할은 BRANCH_WAREHOUSE_NOT_FOUND이고 전사 조회로 대신하지 않는다")
        void rejectsBranchUserWithoutWarehouse() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(search(null, null, null, null, null),
                    new AuthenticatedUser(3L, Role.BRANCH_STAFF, null)));

            assertThat(thrown).isInstanceOf(WarehouseException.class);
            assertErrorCode(thrown, WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
            verify(stockRepository, never()).findActiveWarehouseRows(any(), any());
        }

        @Test
        @DisplayName("허용하지 않는 정렬이면 SORT_NOT_ALLOWED이고 재고를 조회하지 않는다")
        void rejectsUnknownSort() {
            Throwable thrown = catchThrowable(() -> stockService.getStocks(search(null, null, null, null, "unit,asc"),
                    ADMIN));

            assertThat(thrown).isInstanceOfSatisfying(CommonException.class,
                    exception -> assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.SORT_NOT_ALLOWED));
            verify(stockRepository, never()).findActiveWarehouseRows(any(), any());
        }
    }

    @Test
    @DisplayName("현황은 활성 부품 종류, 현재고가 안전재고 미만인 부족, 무재고 행 수와 오늘 포함 최근 7일 조정 건수를 센다")
    void getOverview() {
        given(stockRepository.findActiveWarehouseRows(20L, null)).willReturn(List.of(
                row(1, 10, "A", 20, "강남지점", 0, null),
                row(2, 11, "B", 20, "강남지점", 10, null),
                row(3, 12, "C", 20, "강남지점", 10, null),
                row(4, 13, "D", 20, "강남지점", 100, null),
                row(5, 14, "E", 20, "강남지점", 0, null)));
        given(stockItemReader.readItems(anyCollection())).willReturn(Map.of(
                10L, item(10, "A", "A", 5, true),
                11L, item(11, "B", "B", 50, true),
                12L, item(12, "C", "C", 50, false),
                13L, item(13, "D", "D", 50, true),
                14L, item(14, "E", "E", 0, true)));
        given(stockMovementRepository.countMatching(any())).willReturn(3L);

        StockOverviewResponse overview = stockService.getOverview(BRANCH_MANAGER);

        // 부족: A(0 < 5), B, C. 안전재고 0인 E는 무재고에만 센다.
        assertThat(overview).isEqualTo(new StockOverviewResponse(4, 3, 2, 3));
        ArgumentCaptor<StockMovementSearchCondition> condition = ArgumentCaptor.forClass(StockMovementSearchCondition.class);
        verify(stockMovementRepository).countMatching(condition.capture());
        assertThat(condition.getValue()).isEqualTo(new StockMovementSearchCondition(
                20L, null, null, null, null, Set.of(StockMovementResponseType.ADJUST),
                Instant.parse("2026-12-07T15:00:00Z"), Instant.parse("2026-12-14T15:00:00Z")));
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
