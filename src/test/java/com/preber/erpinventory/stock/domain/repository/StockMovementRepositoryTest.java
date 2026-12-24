package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.adjustment;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.fieldOutbound;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.orderLine;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.global.config.JpaAuditingConfig;
import com.preber.erpinventory.global.jpa.ConstraintViolations;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
class StockMovementRepositoryTest {

    private static final Instant DAY_1 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant DAY_2 = Instant.parse("2026-12-02T00:00:00Z");
    private static final Instant DAY_3 = Instant.parse("2026-12-03T00:00:00Z");
    private static final PageRequest FIRST_PAGE = PageRequest.of(0, 50);
    // snapshotsForNameOrder의 부품명 순위
    private static final Map<Long, Integer> ITEM_NAME_ORDER = Map.of(2L, 0, 1L, 1);

    @Autowired
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private ItemSnapshotRepository itemSnapshotRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private EntityManager entityManager;

    private Warehouse seoul;
    private Warehouse gangnam;
    private Stock seoulItem1;
    private Stock seoulItem2;
    private Stock gangnamItem1;
    // 이 테스트가 저장한 이력 ID. 공유 DB의 다른 테스트 이력을 결과에서 걸러 낸다.
    private final List<Long> ownIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        seoul = warehouseRepository.save(hq(uniqueCode(), "서울 창고"));
        gangnam = warehouseRepository.save(branch(uniqueCode(), "강남지점", seoul));
        seoulItem1 = stockRepository.save(stock(seoul, 1L, "SKU-1"));
        seoulItem2 = stockRepository.save(stock(seoul, 2L, "SKU-2"));
        gangnamItem1 = stockRepository.save(stock(gangnam, 1L, "SKU-1"));
    }

    private static String uniqueCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private StockMovement save(StockMovement movement, Instant createdAt) {
        StockMovement saved = stockMovementRepository.save(movement);
        ownIds.add(saved.getId());
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE stock_movements SET created_at = ?1 WHERE id = ?2")
                .setParameter(1, Timestamp.from(createdAt))
                .setParameter(2, saved.getId())
                .executeUpdate();
        return saved;
    }

    private StockMovement save(Stock stock, StockMovementType type, StockReferenceType referenceType, long delta,
                               Instant createdAt) {
        return save(movement(stock, type, referenceType, delta), createdAt);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    // 이 테스트가 만든 창고로 범위를 좁힌 조건. 공유 DB에 다른 테스트 데이터가 있어도 결과가 흔들리지 않게 한다.
    private StockMovementSearchCondition condition(Long warehouseId, Set<StockMovementResponseType> types) {
        return new StockMovementSearchCondition(null, null, warehouseId, null, types, null, null);
    }

    private List<Long> searchIds(StockMovementSearchCondition condition) {
        return stockMovementRepository.search(condition, null,
                        new SortSpec<>(StockMovementSortField.CREATED_AT, Sort.Direction.ASC), FIRST_PAGE)
                .getContent().stream()
                .map(StockMovementSummaryQueryDto::id)
                .filter(ownIds::contains)
                .toList();
    }

    // 부품명 정렬용 스냅샷. 2번 부품이 1번보다 앞선다. 공유 DB에 남은 스냅샷보다 높은 버전으로 덮어쓴다.
    private void snapshotsForNameOrder() {
        itemSnapshotRepository.upsertUnlessOlder(1L, null, "나사", null, 10L, true, 1_000_000L, DAY_1);
        itemSnapshotRepository.upsertUnlessOlder(2L, null, "가스켓", null, 10L, true, 1_000_000L, DAY_1);
    }

    @Test
    @DisplayName("스냅샷 부품명 정렬은 이름 동률을 이력 ID로 정렬하고 없는 부품명은 양방향 모두 마지막이다")
    void sortsBySnapshotNameAndKeepsMissingItems() {
        itemSnapshotRepository.upsertUnlessOlder(1L, null, "오일", null, 10L, true, 1L, DAY_1);
        itemSnapshotRepository.upsertUnlessOlder(2L, null, "오일", null, 20L, false, 1L, DAY_1);
        Stock unknown = stockRepository.save(stock(seoul, 3L, "OLD%SKU"));
        StockMovement first = save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        StockMovement second = save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        StockMovement missing = save(unknown, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        flushAndClear();
        StockMovementSearchCondition condition = new StockMovementSearchCondition(null, null,
                seoul.getId(), null, null, null, null);

        for (Sort.Direction direction : Sort.Direction.values()) {
            Page<StockMovementSummaryQueryDto> page = stockMovementRepository.search(condition, null,
                    new SortSpec<>(StockMovementSortField.ITEM_NAME, direction), PageRequest.of(0, 2));
            assertThat(page.getContent()).extracting(StockMovementSummaryQueryDto::id)
                    .containsExactly(first.getId(), second.getId());
            assertThat(page.getTotalElements()).isEqualTo(3);
            assertThat(stockMovementRepository.search(condition, null,
                    new SortSpec<>(StockMovementSortField.ITEM_NAME, direction), PageRequest.of(1, 2))
                    .getContent()).extracting(StockMovementSummaryQueryDto::id).containsExactly(missing.getId());
        }
        Page<StockMovementSummaryQueryDto> literal = stockMovementRepository.search(condition, "%",
                new SortSpec<>(StockMovementSortField.CREATED_AT, Sort.Direction.ASC), FIRST_PAGE);
        assertThat(literal.getContent()).extracting(StockMovementSummaryQueryDto::id).containsExactly(missing.getId());
        assertThat(literal.getContent().getFirst().itemName()).isNull();
    }

    @Test
    @DisplayName("스냅샷 이름 변경은 과거 이력에도 적용되며 서울 날짜별 검색 건수를 일괄 조회한다")
    void countsSnapshotSearchBySeoulDay() {
        itemSnapshotRepository.upsertUnlessOlder(1L, null, "기존 이름", null, 10L, true, 1L, DAY_1);
        itemSnapshotRepository.upsertUnlessOlder(1L, null, "엔진오일", null, 10L, true, 2L, DAY_2);
        itemSnapshotRepository.upsertUnlessOlder(2L, null, "브레이크", null, 10L, true, 1L, DAY_1);
        Instant beforeMidnight = Instant.parse("2026-12-01T14:59:59Z");
        Instant midnight = Instant.parse("2026-12-01T15:00:00Z");
        save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, beforeMidnight);
        save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, midnight);
        save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, midnight);
        flushAndClear();
        StockMovementSearchCondition condition = new StockMovementSearchCondition(null, null,
                seoul.getId(), null, null, DAY_1, DAY_3);
        LocalDate first = LocalDate.of(2026, 12, 1);

        assertThat(stockMovementRepository.countMatching(condition, "오일")).isEqualTo(2);
        assertThat(stockMovementRepository.countByDays(condition, "오일", List.of(first, first.plusDays(1))))
                .containsExactly(new DailyMovementCountQueryDto(first, 1),
                        new DailyMovementCountQueryDto(first.plusDays(1), 1));
        assertThat(stockMovementRepository.countMatching(condition, "기존 이름")).isZero();
    }

    @Test
    @DisplayName("범위 창고나 창고 ID만 있는 검색 건수와 날짜별 건수는 그 창고 이력만 센다")
    void countsByWarehouseWithoutType() {
        save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        save(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, 1, DAY_1);
        save(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, 1, DAY_2);
        flushAndClear();
        StockMovementSearchCondition branchScope = new StockMovementSearchCondition(
                gangnam.getId(), null, null, null, null, DAY_1, DAY_3);
        StockMovementSearchCondition hqWarehouse = new StockMovementSearchCondition(
                null, null, gangnam.getId(), null, null, DAY_1, DAY_3);
        LocalDate first = LocalDate.ofInstant(DAY_1, BusinessDate.ZONE);
        LocalDate second = LocalDate.ofInstant(DAY_2, BusinessDate.ZONE);

        for (StockMovementSearchCondition condition : List.of(branchScope, hqWarehouse)) {
            assertThat(stockMovementRepository.countMatching(condition, null)).isEqualTo(2);
            assertThat(stockMovementRepository.countByDays(condition, null, List.of(first, second)))
                    .containsExactly(new DailyMovementCountQueryDto(first, 1), new DailyMovementCountQueryDto(second, 1));
        }
    }

    @Nested
    @DisplayName("이동 유형 검색")
    class MovementTypeFilter {

        private StockMovement poInbound;
        private StockMovement soOutbound;
        private StockMovement fieldOut;
        private StockMovement adjust;
        private StockMovement transferIn;
        private StockMovement transferOut;

        @BeforeEach
        void setUp() {
            poInbound = save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 10, DAY_1);
            soOutbound = save(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -3, DAY_1);
            fieldOut = save(fieldOutbound(seoulItem1, -1, 38_500), DAY_1);
            adjust = save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 5, DAY_1);
            transferIn = save(seoulItem1, StockMovementType.TRANSFER, StockReferenceType.TRANSFER, 4, DAY_1);
            transferOut = save(seoulItem1, StockMovementType.TRANSFER, StockReferenceType.TRANSFER, -4, DAY_1);
            flushAndClear();
        }

        @Test
        @DisplayName("INBOUND는 입고와 증가한 이동을 찾는다")
        void inbound() {
            assertThat(searchIds(condition(seoul.getId(), Set.of(StockMovementResponseType.INBOUND))))
                    .containsExactlyInAnyOrder(poInbound.getId(), transferIn.getId());
        }

        @Test
        @DisplayName("OUTBOUND는 일반 출고, 현장 출고, 감소한 이동을 함께 찾는다")
        void outboundIncludesFieldOutbound() {
            assertThat(searchIds(condition(seoul.getId(), Set.of(StockMovementResponseType.OUTBOUND))))
                    .containsExactlyInAnyOrder(soOutbound.getId(), fieldOut.getId(), transferOut.getId());
        }

        @Test
        @DisplayName("FIELD_OUTBOUND는 현장 출고만 찾는다")
        void fieldOutboundOnly() {
            assertThat(searchIds(condition(seoul.getId(), Set.of(StockMovementResponseType.FIELD_OUTBOUND))))
                    .containsExactly(fieldOut.getId());
        }

        @Test
        @DisplayName("여러 유형은 하나라도 맞으면 찾는다")
        void combinesTypesWithOr() {
            assertThat(searchIds(condition(seoul.getId(),
                    Set.of(StockMovementResponseType.ADJUST, StockMovementResponseType.FIELD_OUTBOUND))))
                    .containsExactlyInAnyOrder(adjust.getId(), fieldOut.getId());
        }
    }

    @Test
    @DisplayName("범위 창고, 창고 유형, 부품, 기록 기간 조건을 모두 만족하는 이력만 찾고 건수를 센다")
    void filtersByScopeTypeItemAndPeriod() {
        StockMovement seoulDay1 = save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        StockMovement seoulDay2 = save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_2);
        StockMovement gangnamDay2 = save(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, 1, DAY_2);
        save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_3);
        flushAndClear();

        StockMovementSearchCondition branchScope = new StockMovementSearchCondition(
                gangnam.getId(), null, null, null, null, DAY_1, DAY_3);
        StockMovementSearchCondition hqType = new StockMovementSearchCondition(
                null, null, null, WarehouseType.HQ, null, DAY_1, DAY_3);
        StockMovementSearchCondition item2 = new StockMovementSearchCondition(
                null, 2L, seoul.getId(), null, null, DAY_1, DAY_3);

        assertThat(searchIds(branchScope)).containsExactly(gangnamDay2.getId());
        assertThat(searchIds(hqType)).containsExactly(seoulDay1.getId(), seoulDay2.getId());
        assertThat(searchIds(item2)).containsExactly(seoulDay2.getId());
        assertThat(stockMovementRepository.countMatching(branchScope)).isEqualTo(1);
        assertThat(stockMovementRepository.countMatching(
                condition(seoul.getId(), null).withCreatedPeriod(DAY_1, DAY_3))).isEqualTo(2);
    }

    static Stream<Arguments> sortCases() {
        return Arrays.stream(StockMovementSortField.values())
                .flatMap(field -> Stream.of(Arguments.of(field, Sort.Direction.ASC), Arguments.of(field, Sort.Direction.DESC)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("sortCases")
    @DisplayName("허용 필드와 방향으로 정렬하고 동률은 id로 정렬한다")
    void sortsByField(StockMovementSortField field, Sort.Direction direction) {
        Stock gangnamItem2 = stockRepository.save(stock(gangnam, 2L, "SKU-2"));
        List<StockMovement> saved = new ArrayList<>();
        saved.add(save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 5, DAY_2));
        saved.add(save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 5, DAY_1));
        saved.add(save(gangnamItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -3, DAY_2));
        saved.add(save(fieldOutbound(gangnamItem2, -1, 1_000), DAY_1));
        saved.add(save(seoulItem1, StockMovementType.TRANSFER, StockReferenceType.TRANSFER, -5, DAY_2));
        saved.add(save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 5, DAY_2));
        flushAndClear();
        snapshotsForNameOrder();
        // 기록 시각을 바꾼 값으로 기대 순서를 계산하도록 다시 읽는다.
        List<Long> expected = stockMovementRepository.findAllById(saved.stream().map(StockMovement::getId).toList())
                .stream()
                .sorted(expectedOrder(field, direction, ITEM_NAME_ORDER))
                .map(StockMovement::getId)
                .toList();

        Page<StockMovementSummaryQueryDto> page = stockMovementRepository.search(
                new StockMovementSearchCondition(null, null, null, null, null, DAY_1, DAY_3), null,
                new SortSpec<>(field, direction), FIRST_PAGE);
        List<Long> result = page.getContent().stream().map(StockMovementSummaryQueryDto::id)
                .filter(ownIds::contains)
                .toList();

        assertThat(result).containsExactlyElementsOf(expected);
    }

    // 저장소 정렬 규칙과 같은 기대 순서. 동률은 id 오름차순이고 기록 시각 내림차순만 id도 내림차순이다.
    private static Comparator<StockMovement> expectedOrder(StockMovementSortField field, Sort.Direction direction,
                                                           Map<Long, Integer> itemNameOrder) {
        Comparator<StockMovement> key = switch (field) {
            case CREATED_AT -> Comparator.comparing(StockMovement::getCreatedAt);
            case ITEM_NAME -> Comparator.comparing(movement -> itemNameOrder.get(movement.getStock().getItemId()));
            case WAREHOUSE_NAME -> Comparator.comparing(movement -> movement.getStock().getWarehouse().getName());
            case MOVEMENT_TYPE -> Comparator.comparing(StockMovement::getResponseType);
            case DELTA_QUANTITY -> Comparator.comparingLong(StockMovement::getDeltaQuantity);
        };
        Comparator<StockMovement> byId = Comparator.comparing(StockMovement::getId);
        boolean descending = direction == Sort.Direction.DESC;
        Comparator<StockMovement> expected = descending ? key.reversed() : key;
        return expected.thenComparing(field == StockMovementSortField.CREATED_AT && descending ? byId.reversed() : byId);
    }

    @Nested
    @DisplayName("필터, 정렬, 페이지 조합")
    class FilterSortAndPage {

        // 다른 테스트 데이터와 겹치지 않는 기간에 이력을 둔다.
        private static final Instant BASE = Instant.parse("2030-03-01T00:00:00Z");
        private static final Instant NEXT_DAY = BASE.plus(1, ChronoUnit.DAYS);
        private static final Instant LAST_DAY = BASE.plus(2, ChronoUnit.DAYS);
        private static final Instant PERIOD_END = BASE.plus(3, ChronoUnit.DAYS);
        private static final int PAGE_SIZE = 2;

        private List<StockMovement> all;

        @BeforeEach
        void setUp() {
            Stock gangnamItem2 = stockRepository.save(stock(gangnam, 2L, "SKU-2"));
            List<Long> ids = Stream.of(
                    save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 5, NEXT_DAY),
                    save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 7, BASE),
                    save(gangnamItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -3, NEXT_DAY),
                    save(fieldOutbound(gangnamItem2, -1, 1_000), BASE),
                    save(seoulItem1, StockMovementType.TRANSFER, StockReferenceType.TRANSFER, -5, NEXT_DAY),
                    save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 2, NEXT_DAY),
                    save(gangnamItem1, StockMovementType.TRANSFER, StockReferenceType.TRANSFER, 4, LAST_DAY),
                    save(gangnamItem2, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -6, LAST_DAY),
                    save(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -2, BASE)
            ).map(StockMovement::getId).toList();
            flushAndClear();
            snapshotsForNameOrder();
            // 기록 시각을 바꾼 값으로 기대 순서를 계산하도록 다시 읽는다.
            all = stockMovementRepository.findAllById(ids);
        }

        static Stream<Arguments> filterSortCases() {
            return Arrays.stream(MovementFilter.values())
                    .flatMap(filter -> sortCases().map(sort -> Arguments.of(filter, sort.get()[0], sort.get()[1])));
        }

        @ParameterizedTest(name = "{0}, {1} {2}")
        @MethodSource("filterSortCases")
        @DisplayName("필터에 맞는 이력만 정렬해 페이지마다 이어지는 순서로 나누고 전체 건수를 센다")
        void sortsAndPagesFilteredMovements(MovementFilter filter, StockMovementSortField field,
                                            Sort.Direction direction) {
            List<Long> expected = all.stream()
                    .filter(movement -> filter.matches(movement, seoul.getId()))
                    .sorted(expectedOrder(field, direction, ITEM_NAME_ORDER))
                    .map(StockMovement::getId)
                    .toList();
            int totalPages = (expected.size() + PAGE_SIZE - 1) / PAGE_SIZE;
            StockMovementSearchCondition condition = filter.condition(seoul.getId(), BASE, PERIOD_END);
            SortSpec<StockMovementSortField> sort = new SortSpec<>(field, direction);

            assertThat(totalPages).as("두 페이지 이상이어야 페이지 경계를 확인할 수 있다").isGreaterThan(1);
            for (int pageNumber = 0; pageNumber < totalPages; pageNumber++) {
                Page<StockMovementSummaryQueryDto> page = stockMovementRepository.search(condition, null, sort,
                        PageRequest.of(pageNumber, PAGE_SIZE));

                assertThat(page.getContent()).as("%d페이지", pageNumber).extracting(StockMovementSummaryQueryDto::id)
                        .containsExactlyElementsOf(expected.subList(pageNumber * PAGE_SIZE,
                                Math.min((pageNumber + 1) * PAGE_SIZE, expected.size())));
                assertThat(page.getTotalElements()).isEqualTo(expected.size());
                assertThat(page.getTotalPages()).isEqualTo(totalPages);
                assertThat(page.hasNext()).isEqualTo(pageNumber < totalPages - 1);
            }
        }
    }

    // 검색 조건과, 같은 조건을 자바로 판정하는 기대값. 창고 ID가 테스트마다 달라 서울 창고 ID를 받는다.
    enum MovementFilter {
        ALL,
        OUTBOUND_TYPE,
        INBOUND_OR_ADJUST_TYPE,
        BRANCH_WAREHOUSE_TYPE,
        SEOUL_WAREHOUSE,
        ITEM_1,
        FROM_NEXT_DAY,
        BRANCH_OUTBOUND;

        StockMovementSearchCondition condition(Long seoulId, Instant from, Instant to) {
            return switch (this) {
                case ALL -> new StockMovementSearchCondition(null, null, null, null, null, from, to);
                case OUTBOUND_TYPE -> new StockMovementSearchCondition(null, null, null, null,
                        Set.of(StockMovementResponseType.OUTBOUND), from, to);
                case INBOUND_OR_ADJUST_TYPE -> new StockMovementSearchCondition(null, null, null, null,
                        Set.of(StockMovementResponseType.INBOUND, StockMovementResponseType.ADJUST), from, to);
                case BRANCH_WAREHOUSE_TYPE -> new StockMovementSearchCondition(null, null, null,
                        WarehouseType.BRANCH, null, from, to);
                case SEOUL_WAREHOUSE -> new StockMovementSearchCondition(null, null, seoulId, null, null,
                        from, to);
                case ITEM_1 -> new StockMovementSearchCondition(null, 1L, null, null, null, from, to);
                case FROM_NEXT_DAY -> new StockMovementSearchCondition(null, null, null, null, null,
                        from.plus(1, ChronoUnit.DAYS), to);
                case BRANCH_OUTBOUND -> new StockMovementSearchCondition(null, null, null,
                        WarehouseType.BRANCH, Set.of(StockMovementResponseType.OUTBOUND), from, to);
            };
        }

        boolean matches(StockMovement movement, Long seoulId) {
            Stock stock = movement.getStock();
            StockMovementResponseType type = movement.getResponseType();
            boolean outbound = type == StockMovementResponseType.OUTBOUND
                    || type == StockMovementResponseType.FIELD_OUTBOUND;
            boolean branch = stock.getWarehouse().getType() == WarehouseType.BRANCH;
            return switch (this) {
                case ALL -> true;
                case OUTBOUND_TYPE -> outbound;
                case INBOUND_OR_ADJUST_TYPE -> type == StockMovementResponseType.INBOUND
                        || type == StockMovementResponseType.ADJUST;
                case BRANCH_WAREHOUSE_TYPE -> branch;
                case SEOUL_WAREHOUSE -> stock.getWarehouse().getId().equals(seoulId);
                case ITEM_1 -> stock.getItemId() == 1L;
                case FROM_NEXT_DAY -> !movement.getCreatedAt().isBefore(FilterSortAndPage.NEXT_DAY);
                case BRANCH_OUTBOUND -> branch && outbound;
            };
        }
    }

    @Test
    @DisplayName("부품의 최근 이력을 기록 시각, ID 내림차순으로 limit건 찾고 범위 창고로 좁힌다")
    void findRecentOfItem() {
        StockMovement oldest = save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_1);
        StockMovement first = save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_3);
        StockMovement second = save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 1, DAY_3);
        StockMovement branch = save(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, 1, DAY_2);
        save(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_3);
        flushAndClear();

        List<StockMovement> recent = stockMovementRepository.findRecentOfItem(1L, seoul.getId(), 2);
        List<StockMovement> branchRecent = stockMovementRepository.findRecentOfItem(1L, gangnam.getId(), 5);

        assertThat(recent).extracting(StockMovement::getId).containsExactly(second.getId(), first.getId());
        assertThat(branchRecent).extracting(StockMovement::getId).containsExactly(branch.getId());
        assertThat(oldest.getId()).isNotIn(recent.stream().map(StockMovement::getId).toList());
    }

    @Test
    @DisplayName("최근 조정 일시는 ADJUST 이력의 최신 기록 시각이고 조정이 없으면 null이다")
    void findLastAdjustedAt() {
        save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 1, DAY_1);
        save(seoulItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, 1, DAY_2);
        save(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 1, DAY_3);
        flushAndClear();

        assertThat(stockMovementRepository.findLastAdjustedAt(seoulItem1.getId())).isEqualTo(DAY_2);
        assertThat(stockMovementRepository.findLastAdjustedAt(seoulItem2.getId())).isNull();
    }

    @Test
    @DisplayName("멱등 키로 이력을 재고, 창고와 함께 찾는다")
    void findWithStockByIdempotencyKey() {
        String key = "ADJ:" + UUID.randomUUID();
        stockMovementRepository.save(adjustment(seoulItem1, 0, 5, "DAMAGE", null, 7L, key));
        flushAndClear();

        StockMovement found = stockMovementRepository.findWithStockByIdempotencyKey(key).orElseThrow();

        assertThat(found.getStock().getWarehouse().getName()).isEqualTo("서울 창고");
        assertThat(found.getNewQuantity()).isEqualTo(5);
        assertThat(stockMovementRepository.findWithStockByIdempotencyKey("ADJ:none")).isEmpty();
    }

    @Test
    @DisplayName("같은 멱등 키를 두 번 저장하면 UK_STOCK_MOVEMENTS_IDEMPOTENCY_KEY 위반이다")
    void rejectsDuplicateIdempotencyKey() {
        String key = "ADJ:" + UUID.randomUUID();
        stockMovementRepository.saveAndFlush(adjustment(seoulItem1, 0, 5, "DAMAGE", null, 7L, key));

        assertThatThrownBy(() -> stockMovementRepository.saveAndFlush(
                adjustment(seoulItem1, 5, 5, "DAMAGE", null, 7L, key)))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, exception -> assertThat(
                        ConstraintViolations.isViolationOf(exception, "uk_stock_movements_idempotency_key")).isTrue());
    }

    @Test
    @DisplayName("멱등 키 없이 원천 주문 ID를 저장하고 다시 읽는다")
    void savesReferenceIdWithoutIdempotencyKey() {
        StockMovement saved = stockMovementRepository.saveAndFlush(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 15L, 1, 5));
        flushAndClear();

        StockMovement found = stockMovementRepository.findById(saved.getId()).orElseThrow();

        assertThat(found.getReferenceId()).isEqualTo(15L);
        assertThat(found.getIdempotencyKey()).isNull();
    }

    @Test
    @DisplayName("같은 원천 주문 라인에 같은 유형의 이력을 또 저장하면 UK_STOCK_MOVEMENTS_REFERENCE_LINE 위반이다")
    void rejectsSecondMovementOfSameReferenceLine() {
        stockMovementRepository.saveAndFlush(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 15L, 1, 5));

        assertThatThrownBy(() -> stockMovementRepository.saveAndFlush(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 15L, 1, 5)))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, exception -> assertThat(
                        ConstraintViolations.isViolationOf(exception, "uk_stock_movements_reference_line")).isTrue());
    }

    @Test
    @DisplayName("원천 주문 ID가 없으면 같은 조합의 이력도 여러 건 저장된다")
    void allowsSameLineWithoutReferenceId() {
        stockMovementRepository.saveAndFlush(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, null, 1, 5));
        stockMovementRepository.saveAndFlush(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, null, 1, 5));

        assertThat(stockMovementRepository.count()).isGreaterThanOrEqualTo(2);
    }

    @ParameterizedTest(name = "메모 {0}")
    @NullSource
    @ValueSource(strings = {"  ", "\t\n"})
    @DisplayName("기타 사유 조정에 메모가 없거나 공백이면 CK_STOCK_MOVEMENTS_ADJUST_OTHER_MEMO 위반이다")
    void rejectsOtherWithoutMemo(String memo) {
        assertThatThrownBy(() -> stockMovementRepository.saveAndFlush(
                adjustment(seoulItem1, 0, 5, "OTHER", memo, 7L, "ADJ:" + UUID.randomUUID())))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, exception -> assertThat(
                        ConstraintViolations.isViolationOf(exception, "ck_stock_movements_adjust_other_memo")).isTrue());
    }

    @Test
    @DisplayName("조정 번호 시퀀스는 호출마다 증가한다")
    void nextAdjustmentNumberSequence() {
        long first = stockMovementRepository.nextAdjustmentNumberSequence();
        long second = stockMovementRepository.nextAdjustmentNumberSequence();

        assertThat(second).isGreaterThan(first);
    }

    @Test
    @DisplayName("구매 주문 입고 원장은 그 주문의 INBOUND 이력만 라인 번호 순으로 재고, 창고와 함께 찾는다")
    void findPurchaseReceiptMovements() {
        long orderId = 700_000L + System.nanoTime() % 100_000;
        StockMovement line2 = stockMovementRepository.save(
                orderLine(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, orderId, 2, 5));
        StockMovement line1 = stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, orderId, 1, 3));
        stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, orderId + 1, 1, 3));
        stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.PURCHASE_ORDER, orderId, 1, -3));
        stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, orderId, 1, 3));
        flushAndClear();

        List<StockMovement> found = stockMovementRepository.findPurchaseReceiptMovements(orderId);

        assertThat(found).extracting(StockMovement::getId).containsExactly(line1.getId(), line2.getId());
        assertThat(found.getFirst().getStock().getWarehouse().getName()).isEqualTo("서울 창고");
    }

    @Test
    @DisplayName("판매 주문 원장은 그 주문의 지정한 방향 이력만 라인 번호 순으로 재고, 창고와 함께 찾는다")
    void findSalesOrderMovements() {
        long orderId = 700_000L + System.nanoTime() % 100_000;
        StockMovement line2 = stockMovementRepository.save(
                orderLine(seoulItem2, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, orderId, 2, -5));
        StockMovement line1 = stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, orderId, 1, -3));
        StockMovement received = stockMovementRepository.save(
                orderLine(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, orderId, 1, 3));
        stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, orderId + 1, 1, -3));
        stockMovementRepository.save(
                orderLine(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.PURCHASE_ORDER, orderId, 1, -3));
        flushAndClear();

        List<StockMovement> shipped = stockMovementRepository.findSalesOrderMovements(orderId, StockMovementType.OUTBOUND);
        List<StockMovement> receipts = stockMovementRepository.findSalesOrderMovements(orderId, StockMovementType.INBOUND);

        assertThat(shipped).extracting(StockMovement::getId).containsExactly(line1.getId(), line2.getId());
        assertThat(shipped.getFirst().getStock().getWarehouse().getName()).isEqualTo("서울 창고");
        assertThat(receipts).extracting(StockMovement::getId).containsExactly(received.getId());
        assertThat(stockMovementRepository.findSalesOrderMovements(orderId + 2, StockMovementType.OUTBOUND)).isEmpty();
    }

    @Test
    @DisplayName("구매 주문 입고 잠금은 트랜잭션 잠금을 잡고 1을 반환한다")
    void lockPurchaseReceipt() {
        assertThat(stockMovementRepository.lockPurchaseReceipt(15L)).isEqualTo(1);
    }

    @Nested
    @DisplayName("본사 주문 입출고 조회")
    class HqOrderMovements {

        private static final Instant FROM = Instant.parse("2026-12-13T15:00:00Z");
        private static final Instant TO = Instant.parse("2026-12-20T15:00:00Z");
        private static final Instant IN_PERIOD = Instant.parse("2026-12-18T01:00:00Z");

        @Test
        @DisplayName("주문 하나의 원장 행 여러 개는 가장 이른 기록 시각으로 1건이다")
        void groupsLinesOfOneOrder() {
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 101L, 1, 5),
                    IN_PERIOD.plusSeconds(1));
            save(orderLine(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 101L, 2, 3),
                    IN_PERIOD);
            save(orderLine(seoulItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, 101L, 1, -2),
                    IN_PERIOD);

            List<OrderMovementQueryDto> result = stockMovementRepository.findHqOrderMovements(FROM, TO);

            assertThat(result).containsExactlyInAnyOrder(
                    new OrderMovementQueryDto(StockMovementType.INBOUND, 101L, IN_PERIOD),
                    new OrderMovementQueryDto(StockMovementType.OUTBOUND, 101L, IN_PERIOD));
        }

        @Test
        @DisplayName("지점 창고와 비활성 본사 창고의 이력은 제외한다")
        void excludesBranchAndInactiveWarehouses() {
            Warehouse closed = warehouseRepository.save(hq(uniqueCode(), "폐쇄 창고"));
            Stock closedItem = stockRepository.save(stock(closed, 1L, "SKU-1"));
            closed.changeActive(false);
            save(orderLine(gangnamItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, 201L, 1, -1),
                    IN_PERIOD);
            save(orderLine(closedItem, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 202L, 1, 1),
                    IN_PERIOD);

            assertThat(stockMovementRepository.findHqOrderMovements(FROM, TO)).isEmpty();
        }

        @Test
        @DisplayName("PO 입고와 SO 출고가 아니거나 참조 문서 ID가 없는 이력은 제외한다")
        void excludesOtherMovements() {
            save(adjustment(seoulItem1, 0, 5, "DAMAGE", null, 1L, UUID.randomUUID().toString()), IN_PERIOD);
            save(fieldOutbound(seoulItem1, -1, 1000), IN_PERIOD);
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.SALES_ORDER, 301L, 1, 1),
                    IN_PERIOD);
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, null, 1, 1),
                    IN_PERIOD);

            assertThat(stockMovementRepository.findHqOrderMovements(FROM, TO)).isEmpty();
        }

        @Test
        @DisplayName("기간은 시작 시각을 포함하고 종료 시각을 제외한다")
        void appliesHalfOpenPeriod() {
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 401L, 1, 1), FROM);
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 402L, 1, 1), TO);

            assertThat(stockMovementRepository.findHqOrderMovements(FROM, TO))
                    .containsExactly(new OrderMovementQueryDto(StockMovementType.INBOUND, 401L, FROM));
        }

        @Test
        @DisplayName("주문의 최초 원장 시각이 기간 시작 전이면 이후 원장도 집계하지 않는다")
        void excludesOrdersStartedBeforePeriod() {
            save(orderLine(seoulItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 501L, 1, 1),
                    FROM.minusNanos(1_000));
            save(orderLine(seoulItem2, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 501L, 2, 1),
                    FROM.plusNanos(1_000));

            assertThat(stockMovementRepository.findHqOrderMovements(FROM, TO)).isEmpty();
        }
    }
}
