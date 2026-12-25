package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.global.config.JpaAuditingConfig;
import com.preber.erpinventory.global.jpa.ConstraintViolations;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.support.PageableExecutionUtils;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
class StockRepositoryTest {

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private ItemSnapshotRepository itemSnapshotRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private EntityManager entityManager;

    private Warehouse seoul;
    private Warehouse gangnam;
    private Warehouse closed;

    @BeforeEach
    void setUp() {
        seoul = warehouseRepository.save(hq(uniqueCode(), "서울 창고"));
        gangnam = warehouseRepository.save(branch(uniqueCode(), "강남지점", seoul));
        closed = warehouseRepository.save(branch(uniqueCode(), "폐쇄지점", seoul));
        closed.changeActive(false);
    }

    private static String uniqueCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private Stock save(Warehouse warehouse, long itemId, long currentQuantity) {
        return stockRepository.save(stock(warehouse, itemId, "SKU-" + itemId, currentQuantity));
    }

    private StockMovement saveMovement(Stock stock, StockMovementType type, StockReferenceType referenceType,
                                       Instant createdAt) {
        StockMovement saved = stockMovementRepository.save(movement(stock, type, referenceType, 1));
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE stock_movements SET created_at = ?1 WHERE id = ?2")
                .setParameter(1, Timestamp.from(createdAt))
                .setParameter(2, saved.getId())
                .executeUpdate();
        return saved;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private void snapshot(long itemId, String name, long safety, boolean active) {
        itemSnapshotRepository.upsertUnlessOlder(itemId, null, name, null, safety, active, 1, Instant.parse("2026-12-03T00:00:00Z"));
    }

    @Nested
    @DisplayName("활성 창고 재고 행 조회")
    class FindActiveWarehouseRows {

        @Test
        @DisplayName("활성 창고의 재고 행만 창고명과 함께 찾고, 최근 조정 일시는 ADJUST 이력의 최신 기록 시각이다")
        void findsActiveRowsWithLastAdjustedAt() {
            Stock adjusted = save(seoul, 1L, 10);
            Stock notAdjusted = save(gangnam, 1L, 0);
            save(closed, 1L, 5);
            saveMovement(adjusted, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-01T00:00:00Z"));
            saveMovement(adjusted, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-03T00:00:00Z"));
            saveMovement(adjusted, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER,
                    Instant.parse("2026-12-05T00:00:00Z"));
            saveMovement(notAdjusted, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER,
                    Instant.parse("2026-12-05T00:00:00Z"));
            flushAndClear();

            List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(
                    null, List.of(seoul.getId(), gangnam.getId(), closed.getId()));

            assertThat(rows).containsExactlyInAnyOrder(
                    new StockQueryDto(adjusted.getId(), 1L, "SKU-1", seoul.getId(), "서울 창고", 10,
                            Instant.parse("2026-12-03T00:00:00Z")),
                    new StockQueryDto(notAdjusted.getId(), 1L, "SKU-1", gangnam.getId(), "강남지점", 0, null));
        }

        @Test
        @DisplayName("범위 창고를 주면 그 창고의 행만 찾는다")
        void filtersByScopeWarehouse() {
            save(seoul, 1L, 10);
            Stock branchStock = save(gangnam, 2L, 3);
            flushAndClear();

            List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(gangnam.getId(), null);

            assertThat(rows).extracting(StockQueryDto::id).containsExactly(branchStock.getId());
        }

        @Test
        @DisplayName("범위 창고와 창고 목록을 함께 주면 둘 다 맞는 행만 찾는다")
        void combinesScopeAndWarehouseIds() {
            save(seoul, 1L, 10);
            flushAndClear();

            List<StockQueryDto> rows = stockRepository.findActiveWarehouseRows(gangnam.getId(), List.of(seoul.getId()));

            assertThat(rows).isEmpty();
        }
    }

    @Nested
    @DisplayName("스냅샷을 조인하는 재고 목록 조회")
    class SearchWithSnapshot {

        private List<Long> ids;
        private StockSearchCondition all;

        @BeforeEach
        void seed() {
            Stock first = stockRepository.save(stock(seoul, 10L, "ENG-OIL-01", 0));
            Stock second = stockRepository.save(stock(seoul, 11L, "BRK-PAD-01", 30));
            Stock third = stockRepository.save(stock(seoul, 12L, "FLT-AIR-01", 300));
            Stock fourth = stockRepository.save(stock(gangnam, 10L, "ENG-OIL-01", 50));
            Stock fifth = stockRepository.save(stock(gangnam, 99L, "OLD-PART-99", 5));
            save(closed, 10L, 0);
            ids = List.of(first.getId(), second.getId(), third.getId(), fourth.getId(), fifth.getId());
            all = new StockSearchCondition(null, List.of(seoul.getId(), gangnam.getId(), closed.getId()), null, null);
            saveMovement(second, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-01T00:00:00Z"));
            saveMovement(third, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-03T00:00:00Z"));
            saveMovement(fourth, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-02T00:00:00Z"));
            saveMovement(fourth, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT,
                    Instant.parse("2026-12-03T00:00:00Z"));
            saveMovement(first, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER,
                    Instant.parse("2026-12-04T00:00:00Z"));
            flushAndClear();
            snapshot(10L, "ENG-OIL-01", "엔진오일", 50, true);
            snapshot(11L, "BRK-PAD-01", "브레이크 패드", 40, true);
            snapshot(12L, "FLT-AIR-01", "에어필터", 100, false);
            snapshot(99L, "OLD-PART-99", "폐기 부품", 0, false);
        }

        static Stream<Arguments> sortCases() {
            return Stream.of(
                    Arguments.of("itemSku,asc", List.of(2, 1, 4, 3, 5)),
                    Arguments.of("itemSku,desc", List.of(5, 3, 1, 4, 2)),
                    Arguments.of("itemName,asc", List.of(2, 3, 1, 4, 5)),
                    Arguments.of("itemName,desc", List.of(5, 1, 4, 3, 2)),
                    Arguments.of("warehouseName,asc", List.of(4, 5, 1, 2, 3)),
                    Arguments.of("warehouseName,desc", List.of(1, 2, 3, 4, 5)),
                    Arguments.of("currentQuantity,asc", List.of(1, 5, 2, 4, 3)),
                    Arguments.of("currentQuantity,desc", List.of(3, 4, 2, 5, 1)),
                    Arguments.of("safetyQuantity,asc", List.of(5, 2, 1, 4, 3)),
                    Arguments.of("safetyQuantity,desc", List.of(3, 1, 4, 2, 5)),
                    Arguments.of("status,asc", List.of(1, 2, 4, 5, 3)),
                    Arguments.of("status,desc", List.of(3, 4, 5, 2, 1)),
                    Arguments.of("lastAdjustedAt,asc", List.of(2, 3, 4, 1, 5)),
                    Arguments.of("lastAdjustedAt,desc", List.of(4, 3, 2, 5, 1)),
                    Arguments.of("shortagePriority,asc", List.of(1, 2, 4, 5, 3)),
                    Arguments.of("shortagePriority,desc", List.of(3, 5, 4, 2, 1)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("sortCases")
        @DisplayName("모든 정렬의 첫 번째, 두 번째, 마지막, 범위 밖 페이지에 동일한 전체 건수와 기존 순서를 적용한다")
        void sortsAndPages(String sortKey, List<Integer> order) {
            List<Long> expectedIds = order.stream().map(i -> ids.get(i - 1)).toList();
            SortSpec<StockSortField> sort = SortParser.parse(sortKey, StockSortField.class, StockSortField.ITEM_NAME);

            for (int page = 0; page < 4; page++) {
                Page<StockSummaryQueryDto> result = searchPage(all, sort, PageRequest.of(page, 2));
                List<Long> expectedPage = expectedIds.stream().skip(page * 2L).limit(2L).toList();
                assertThat(result.getTotalElements()).isEqualTo(5);
                assertThat(result.getContent()).as("정렬 %s 페이지 %s", sortKey, page)
                        .extracting(StockSummaryQueryDto::id).containsExactlyElementsOf(expectedPage);
            }
        }

        @Test
        @DisplayName("부품명과 안전재고를 스냅샷에서 가져오며 비활성 부품의 재고도 포함한다")
        void readsNameAndSafetyFromSnapshot() {
            Page<StockSummaryQueryDto> result = search(all, null, 10);

            assertThat(result.getContent()).extracting(StockSummaryQueryDto::id)
                    .containsExactly(ids.get(1), ids.get(2), ids.get(0), ids.get(3), ids.get(4));
            StockSummaryQueryDto inactive = result.getContent().getLast();
            assertThat(inactive.itemName()).isEqualTo("폐기 부품");
            assertThat(inactive.safetyQuantity()).isZero();
            StockSummaryQueryDto adjusted = result.getContent().get(3);
            assertThat(adjusted.itemName()).isEqualTo("엔진오일");
            assertThat(adjusted.safetyQuantity()).isEqualTo(50);
            assertThat(adjusted.lastAdjustedAt()).isEqualTo(Instant.parse("2026-12-03T00:00:00Z"));
            assertThat(result.getContent().get(2).lastAdjustedAt()).isNull();
        }

        @Test
        @DisplayName("부족 필터는 안전재고가 있는 무재고를 포함하며 검색 및 창고 범위와 함께 적용한다")
        void appliesCombinedFilters() {
            Page<StockSummaryQueryDto> low = search(
                    new StockSearchCondition(seoul.getId(), all.warehouseIds(), "01", StockStatusFilter.LOW), null, 10);
            assertThat(low.getContent()).extracting(StockSummaryQueryDto::id).containsExactly(ids.get(1), ids.get(0));
            assertThat(search(new StockSearchCondition(gangnam.getId(), all.warehouseIds(), "엔진오일", StockStatusFilter.LOW),
                    null, 10)).isEmpty();

            Page<StockSummaryQueryDto> normal = search(
                    new StockSearchCondition(null, all.warehouseIds(), "eng-oil", StockStatusFilter.NORMAL), null, 10);
            assertThat(normal.getContent()).extracting(StockSummaryQueryDto::id).containsExactly(ids.get(3));
        }

        @Test
        @DisplayName("안전재고 0인 양수 재고와 정확히 2.5배인 재고는 정상이고 안전재고 0인 무재고는 부족에 포함하지 않는다")
        void preservesStatusBoundaries() {
            Warehouse branch = warehouseRepository.findById(gangnam.getId()).orElseThrow();
            Stock zeroSafety = stockRepository.save(stock(branch, 51L, "EDGE-51", 10));
            Stock zeroStock = stockRepository.save(stock(branch, 52L, "EDGE-52", 0));
            Stock exactRatio = stockRepository.save(stock(branch, 53L, "EDGE-53", 25));
            Stock overstock = stockRepository.save(stock(branch, 54L, "EDGE-54", 26));
            flushAndClear();
            snapshot(51L, "EDGE-51", "A", 0, true);
            snapshot(52L, "EDGE-52", "B", 0, true);
            snapshot(53L, "EDGE-53", "C", 10, true);
            snapshot(54L, "EDGE-54", "D", 10, true);

            assertThat(search(new StockSearchCondition(branch.getId(), null, "EDGE", StockStatusFilter.NORMAL), null, 10))
                    .extracting(StockSummaryQueryDto::id).containsExactly(zeroSafety.getId(), exactRatio.getId());
            assertThat(search(new StockSearchCondition(branch.getId(), null, "EDGE", StockStatusFilter.OUT_OF_STOCK), null, 10))
                    .extracting(StockSummaryQueryDto::id).containsExactly(zeroStock.getId());
            assertThat(search(new StockSearchCondition(branch.getId(), null, "EDGE", StockStatusFilter.OVERSTOCK), null, 10))
                    .extracting(StockSummaryQueryDto::id).containsExactly(overstock.getId());
            assertThat(search(new StockSearchCondition(branch.getId(), null, "EDGE", StockStatusFilter.LOW), null, 10))
                    .isEmpty();
        }

        @Test
        @DisplayName("검색어의 퍼센트와 밑줄은 와일드카드로 처리하지 않는다")
        void searchesLiteralWildcardCharacters() {
            entityManager.clear();
            Warehouse branch = warehouseRepository.findById(gangnam.getId()).orElseThrow();
            Stock percent = stockRepository.save(stock(branch, 41L, "A%_B", 1));
            stockRepository.save(stock(branch, 42L, "AXYB", 1));
            flushAndClear();
            snapshot(41L, "A%_B", "100%필터", 1, true);
            snapshot(42L, "AXYB", "100X필터", 1, true);

            assertThat(search(new StockSearchCondition(branch.getId(), null, "%_", null), null, 10))
                    .extracting(StockSummaryQueryDto::id).containsExactly(percent.getId());
            assertThat(search(new StockSearchCondition(branch.getId(), null, "100%", null), null, 10))
                    .extracting(StockSummaryQueryDto::id).containsExactly(percent.getId());
        }

        @Test
        @DisplayName("검색어는 재고가 아니라 스냅샷의 부품 코드와 부품명에서 찾는다")
        void searchesSnapshotSku() {
            snapshot(10L, "SNAPSHOT-ONLY", "엔진오일", 50, true);
            StockSearchCondition condition =
                    new StockSearchCondition(null, all.warehouseIds(), "snapshot-only", null);

            assertThat(search(condition, null, 1)).extracting(StockSummaryQueryDto::id).containsExactly(ids.get(0));
            assertThat(stockRepository.countMatching(condition)).isEqualTo(2);
        }

        private void snapshot(long itemId, String sku, String name, long safety, boolean active) {
            itemSnapshotRepository.upsertUnlessOlder(itemId, sku, name, null, safety, active, 1,
                    Instant.parse("2026-12-03T00:00:00Z"));
        }

        private Page<StockSummaryQueryDto> searchPage(StockSearchCondition condition, SortSpec<StockSortField> sort,
                                                      PageRequest page) {
            return PageableExecutionUtils.getPage(stockRepository.search(condition, sort, page), page,
                    () -> stockRepository.countMatching(condition));
        }

        private Page<StockSummaryQueryDto> search(StockSearchCondition condition, String sortKey, int size) {
            return searchPage(condition, SortParser.parse(sortKey, StockSortField.class, StockSortField.ITEM_NAME),
                    PageRequest.of(0, size));
        }
    }

    @Test
    @DisplayName("부품 코드, 부품명 및 창고명은 DB의 한국어 정렬로 가나다순 정렬한다")
    void sortsTextByKoreanCollation() {
        List<String> texts = List.of("다람쥐", "가방", "하늘", "나무", "가나");
        List<Long> warehouseIds = new ArrayList<>();
        Map<String, Long> stockIds = new HashMap<>();
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i);
            Warehouse site = warehouseRepository.save(hq(uniqueCode(), text));
            warehouseIds.add(site.getId());
            stockIds.put(text, stockRepository.save(stock(site, 100L + i, text, 10)).getId());
            snapshot(100L + i, text, 5, true);
        }
        flushAndClear();
        List<Long> ascending = Stream.of("가나", "가방", "나무", "다람쥐", "하늘").map(stockIds::get).toList();

        StockSearchCondition condition = new StockSearchCondition(null, warehouseIds, null, null);
        for (String field : List.of("itemSku", "itemName", "warehouseName")) {
            for (String direction : List.of("asc", "desc")) {
                SortSpec<StockSortField> sort = SortParser.parse(field + "," + direction, StockSortField.class, StockSortField.ITEM_NAME);
                assertThat(stockRepository.search(condition, sort, PageRequest.of(0, 50)))
                        .as("가나다순 정렬 %s,%s", field, direction).extracting(StockSummaryQueryDto::id)
                        .containsExactlyElementsOf(direction.equals("asc") ? ascending : ascending.reversed());
            }
        }
    }

    @Test
    @DisplayName("현황은 활성 창고에 재고가 있는 활성 부품 종류와 창고별 부족과 무재고를 집계한다")
    void aggregatesOverviewFromActiveWarehouseRows() {
        save(seoul, 10L, 0);
        save(gangnam, 10L, 8);
        save(seoul, 11L, 5);
        save(gangnam, 12L, 0);
        save(gangnam, 13L, 0);
        save(closed, 14L, 0);
        flushAndClear();
        snapshot(10L, "A", 10, true);
        snapshot(11L, "B", 10, false);
        snapshot(12L, "C", 0, true);
        snapshot(14L, "D", 10, true);
        snapshot(15L, "재고 미등록", 10, true);

        assertThat(stockRepository.aggregateActiveWarehouseStocks(null))
                .isEqualTo(new StockOverviewQueryDto(2, 3, 3));
        assertThat(stockRepository.aggregateActiveWarehouseStocks(gangnam.getId()))
                .isEqualTo(new StockOverviewQueryDto(2, 1, 2));
        assertThat(stockRepository.aggregateActiveWarehouseStocks(closed.getId()))
                .isEqualTo(new StockOverviewQueryDto(0, 0, 0));
    }

    @Test
    @DisplayName("부품의 활성 창고 재고를 창고와 함께 창고 ID 순서로 찾는다")
    void findActiveWarehouseStocksOfItem() {
        save(gangnam, 7L, 3);
        save(seoul, 7L, 10);
        save(closed, 7L, 5);
        save(seoul, 8L, 1);
        flushAndClear();

        List<Stock> all = stockRepository.findActiveWarehouseStocksOfItem(7L, null).stream()
                .filter(stock -> List.of(seoul.getId(), gangnam.getId(), closed.getId())
                        .contains(stock.getWarehouse().getId()))
                .toList();
        List<Stock> scoped = stockRepository.findActiveWarehouseStocksOfItem(7L, gangnam.getId());

        assertThat(all).extracting(stock -> stock.getWarehouse().getName()).containsExactly("서울 창고", "강남지점");
        assertThat(scoped).extracting(stock -> stock.getWarehouse().getId()).containsExactly(gangnam.getId());
    }

    @Test
    @DisplayName("같은 창고와 부품의 재고 행을 두 번 저장하면 UK_STOCKS_WAREHOUSE_ITEM 위반이다")
    void rejectsDuplicateWarehouseItem() {
        save(seoul, 1L, 0);
        flushAndClear();
        Warehouse warehouse = warehouseRepository.findById(seoul.getId()).orElseThrow();

        assertThatThrownBy(() -> stockRepository.saveAndFlush(stock(warehouse, 1L, "SKU-1")))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, exception ->
                        assertThat(ConstraintViolations.isViolationOf(exception, "uk_stocks_warehouse_item")).isTrue());
    }

    @Test
    @DisplayName("잠금 조회는 지정한 창고의 요청한 부품 재고만 부품 ID 오름차순으로 찾는다")
    void findAllForUpdateOrdersByItemId() {
        Stock second = save(seoul, 302L, 5);
        Stock first = save(seoul, 301L, 3);
        save(seoul, 303L, 7);
        save(gangnam, 301L, 9);
        flushAndClear();

        List<Stock> stocks = stockRepository.findAllForUpdate(seoul.getId(), List.of(302L, 301L, 304L));

        assertThat(stocks).extracting(Stock::getId).containsExactly(first.getId(), second.getId());
    }

    @Nested
    @DisplayName("창고와 부품 ID 목록으로 재고 행 조회")
    class FindAllByWarehouseAndItemIds {

        @Test
        @DisplayName("지정한 창고의 요청한 부품 재고만 찾고, 다른 창고의 같은 부품 재고는 제외한다")
        void findsOnlyRequestedWarehouseAndItems() {
            Stock target = save(seoul, 214L, 12);
            save(seoul, 300L, 7);
            save(gangnam, 214L, 99);
            flushAndClear();

            List<Stock> stocks = stockRepository.findAllByWarehouse_IdAndItemIdIn(seoul.getId(), List.of(214L, 215L));

            assertThat(stocks).extracting(Stock::getId).containsExactly(target.getId());
        }
    }

    @Nested
    @DisplayName("부품 선택 목록 조회")
    class SearchItemOptions {

        private static final Instant SYNCED_AT = Instant.parse("2026-12-03T00:00:00Z");

        @BeforeEach
        void seed() {
            option(101L, "ENG-OIL", "엔진오일", 12L, 10, true);
            option(102L, "ENG-FLT", "오일필터", 12L, 10, true);
            option(103L, "AIR-FLT", "에어필터", 13L, 4, true);
            option(104L, "BRK-PAD", "브레이크 패드", 2L, 0, true);
            option(105L, "WIP-100%", "와이퍼", 21L, 5, true);
            option(106L, "IGN-PLG", "점화플러그", 12L, 3, true);
            option(107L, "OLD-FLT", "단종 필터", 12L, 10, false);
            save(seoul, 101L, 5);
            save(seoul, 102L, 20);
            save(seoul, 103L, 2);
            save(seoul, 104L, 0);
            save(seoul, 107L, 0);
            save(gangnam, 105L, 1);
            flushAndClear();
        }

        private void option(long itemId, String sku, String name, long categoryId, long safety,
                            boolean active) {
            itemSnapshotRepository.upsertUnlessOlder(itemId, sku, name, categoryId, safety, active, 1,
                    SYNCED_AT);
        }

        private StockItemOptionCondition condition(String keyword, List<Long> categoryIds, boolean shortageOnly) {
            return new StockItemOptionCondition(seoul.getId(), keyword, categoryIds, shortageOnly);
        }

        private List<Long> itemIds(StockItemOptionCondition condition, boolean ascending, int page, int size) {
            return stockRepository.searchItemOptions(condition, ascending, PageRequest.of(page, size)).stream()
                    .map(StockItemOptionQueryDto::itemId)
                    .toList();
        }

        @Test
        @DisplayName("재고 비율 오름차순이고 안전재고 0은 재고 행 묶음의 끝, 재고 행이 없는 부품은 맨 뒤, 같으면 ID 순서다")
        void ordersByRatioAscending() {
            assertThat(itemIds(condition(null, null, false), true, 0, 10)).containsExactly(101L, 103L, 102L, 104L, 105L, 106L);
        }

        @Test
        @DisplayName("내림차순에서도 안전재고 0과 재고 행이 없는 부품은 뒤에 두고 비율이 같으면 ID 오름차순이다")
        void ordersByRatioDescending() {
            assertThat(itemIds(condition(null, null, false), false, 0, 10)).containsExactly(102L, 101L, 103L, 104L, 105L, 106L);
        }

        @Test
        @DisplayName("다른 창고의 재고는 쓰지 않고 재고 행이 없으면 현재고 0, 미보유로 준다")
        void joinsOnlySelectedWarehouse() {
            List<StockItemOptionQueryDto> rows = stockRepository.searchItemOptions(
                    condition("와이퍼", null, false), true, PageRequest.of(0, 10));

            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.stocked()).isFalse();
                assertThat(row.currentQuantity()).isZero();
                assertThat(row.safetyQuantity()).isEqualTo(5L);
                assertThat(row.categoryId()).isEqualTo(21L);
            });
        }

        @Test
        @DisplayName("페이지는 정렬한 뒤 자른다")
        void pagesAfterSorting() {
            assertThat(itemIds(condition(null, null, false), true, 1, 2)).containsExactly(102L, 104L);
        }

        @Test
        @DisplayName("검색 일치 건수는 부족 필터 전 활성 부품 수이고 부족 건수는 재고 행이 있고 현재고가 안전재고 미만인 부품 수다")
        void countsMatchedAndShortage() {
            StockItemOptionCountQueryDto counts = stockRepository.countItemOptions(condition(null, null, true));

            assertThat(counts.matchedCount()).isEqualTo(6L);
            assertThat(counts.shortageCount()).isEqualTo(2L);
        }

        @Test
        @DisplayName("부족만 보면 재고 행이 있고 현재고가 안전재고 미만인 부품만 준다")
        void filtersShortageOnly() {
            assertThat(itemIds(condition(null, null, true), true, 0, 10)).containsExactly(101L, 103L);
        }

        static Stream<Arguments> keywordCases() {
            return Stream.of(
                    Arguments.of("필터", List.of(103L, 102L)),
                    Arguments.of("flt", List.of(103L, 102L)),
                    Arguments.of("%", List.of(105L)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("keywordCases")
        @DisplayName("검색어는 부품명과 부품 코드에서 대소문자 없이 글자 그대로 찾고 비활성 부품은 뺀다")
        void filtersByKeyword(String keyword, List<Long> expected) {
            assertThat(itemIds(condition(keyword, null, false), true, 0, 10)).containsExactlyElementsOf(expected);
        }

        static Stream<Arguments> categoryCases() {
            return Stream.of(
                    Arguments.of(List.of(12L), List.of(101L, 102L, 106L)),
                    Arguments.of(List.of(1L, 12L, 13L), List.of(101L, 103L, 102L, 106L)),
                    Arguments.of(List.of(2L, 21L), List.of(104L, 105L)),
                    Arguments.of(List.of(2L), List.of(104L)));
        }

        @ParameterizedTest(name = "분류 {0}")
        @MethodSource("categoryCases")
        @DisplayName("분류 ID 목록 중 하나에 속한 부품만 주고 건수도 같은 조건으로 센다")
        void filtersByCategory(List<Long> categoryIds, List<Long> expected) {
            assertThat(itemIds(condition(null, categoryIds, false), true, 0, 10)).containsExactlyElementsOf(expected);
            assertThat(stockRepository.countItemOptions(condition(null, categoryIds, false)).matchedCount())
                    .isEqualTo(expected.size());
        }
    }
}
