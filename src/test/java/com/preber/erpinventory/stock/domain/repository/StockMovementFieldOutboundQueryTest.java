package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.fieldOutbound;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpinventory.global.config.JpaAuditingConfig;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

/**
 * 지점 대시보드 현장 출고 집계, 목록, 부품별 수량 합 쿼리를 검증한다.
 * 테스트마다 새 창고를 만들고 그 창고로 조회해 공유 DB의 다른 테스트 데이터가 결과에 섞이지 않게 한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
class StockMovementFieldOutboundQueryTest {

    // 2026-12-14 00:00 (서울) 이상, 2026-12-15 00:00 (서울) 미만
    private static final Instant FROM = Instant.parse("2026-12-13T15:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-14T15:00:00Z");

    @Autowired
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private EntityManager entityManager;

    private Warehouse gangnam;
    private Warehouse seocho;
    private Stock gangnamItem1;
    private Stock gangnamItem2;
    private Stock seochoItem1;

    @BeforeEach
    void setUp() {
        Warehouse seoul = warehouseRepository.save(hq(uniqueCode(), "서울 창고"));
        gangnam = warehouseRepository.save(branch(uniqueCode(), "강남지점", seoul));
        seocho = warehouseRepository.save(branch(uniqueCode(), "서초지점", seoul));
        gangnamItem1 = stockRepository.save(stock(gangnam, 1L, "SKU-1"));
        gangnamItem2 = stockRepository.save(stock(gangnam, 2L, "SKU-2"));
        seochoItem1 = stockRepository.save(stock(seocho, 1L, "SKU-1"));
    }

    private static String uniqueCode() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private StockMovement save(StockMovement movement, Instant createdAt) {
        StockMovement saved = stockMovementRepository.save(movement);
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE stock_movements SET created_at = ?1 WHERE id = ?2")
                .setParameter(1, Timestamp.from(createdAt))
                .setParameter(2, saved.getId())
                .executeUpdate();
        return saved;
    }

    private StockMovement saveFieldOutbound(Stock stock, String workOrderNumber, long delta, Instant createdAt) {
        return save(fieldOutbound(stock, workOrderNumber, "REPAIR", delta, 1_000L, 7L), createdAt);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private List<Long> listIds(int limit) {
        return stockMovementRepository.findFieldOutbounds(gangnam.getId(), FROM, TO, limit).stream()
                .map(StockMovement::getId)
                .toList();
    }

    private List<String> workOrderNumbers() {
        return stockMovementRepository.summarizeFieldOutboundWorkOrders(gangnam.getId(), FROM, TO).stream()
                .map(FieldOutboundWorkOrderQueryDto::workOrderNumber)
                .toList();
    }

    @Nested
    @DisplayName("조회 대상")
    class Target {

        @Test
        @DisplayName("시작 시각 00:00은 포함하고 다음 날 00:00과 그 이전 시각은 제외한다")
        void includesStartAndExcludesEnd() {
            StockMovement atStart = saveFieldOutbound(gangnamItem1, "WO-START", -1, FROM);
            StockMovement beforeEnd = saveFieldOutbound(gangnamItem1, "WO-LAST", -1, TO.minusSeconds(1));
            saveFieldOutbound(gangnamItem1, "WO-BEFORE", -1, FROM.minusSeconds(1));
            saveFieldOutbound(gangnamItem1, "WO-END", -1, TO);
            flushAndClear();

            assertThat(listIds(10)).containsExactly(beforeEnd.getId(), atStart.getId());
            assertThat(workOrderNumbers()).containsExactlyInAnyOrder("WO-START", "WO-LAST");
        }

        @Test
        @DisplayName("다른 창고의 현장 출고와 원천 유형이 FIELD_OUTBOUND가 아닌 이력은 제외한다")
        void excludesOtherWarehouseAndReferenceTypes() {
            Instant at = FROM.plusSeconds(3600);
            StockMovement target = saveFieldOutbound(gangnamItem1, "WO-0001", -1, at);
            saveFieldOutbound(seochoItem1, "WO-0002", -1, at);
            save(movement(gangnamItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -2), at);
            save(movement(gangnamItem1, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, -1), at);
            save(movement(gangnamItem1, StockMovementType.INBOUND, StockReferenceType.PURCHASE_ORDER, 5), at);
            flushAndClear();

            assertThat(listIds(10)).containsExactly(target.getId());
            assertThat(workOrderNumbers()).containsExactly("WO-0001");
        }
    }

    @Test
    @DisplayName("작업 번호별로 사유, 가장 이른 기록 시각, 수량 합, 금액 합을 집계한다")
    void summarizesByWorkOrder() {
        Instant first = FROM.plusSeconds(3600);
        Instant second = FROM.plusSeconds(3601);
        save(fieldOutbound(gangnamItem2, "WO-A", "REPLACEMENT", -3, 500L, 7L), second);
        save(fieldOutbound(gangnamItem1, "WO-A", "REPLACEMENT", -2, 1_000L, 7L), first);
        save(fieldOutbound(gangnamItem1, "WO-B", "OTHER", -4, 0L, 8L), second);
        flushAndClear();

        List<FieldOutboundWorkOrderQueryDto> workOrders = stockMovementRepository
                .summarizeFieldOutboundWorkOrders(gangnam.getId(), FROM, TO).stream()
                .sorted(Comparator.comparing(FieldOutboundWorkOrderQueryDto::workOrderNumber))
                .toList();

        assertThat(workOrders).containsExactly(
                new FieldOutboundWorkOrderQueryDto("WO-A", "REPLACEMENT", first, 5, 3_500),
                new FieldOutboundWorkOrderQueryDto("WO-B", "OTHER", second, 4, 0));
    }

    @Test
    @DisplayName("목록은 기록 시각 내림차순, 같은 시각은 ID 내림차순이며 limit건까지 가져온다")
    void listsByCreatedAtAndIdDescendingWithLimit() {
        Instant early = FROM.plusSeconds(60);
        Instant late = FROM.plusSeconds(120);
        StockMovement earlyFirst = saveFieldOutbound(gangnamItem1, "WO-0001", -1, early);
        StockMovement lateFirst = saveFieldOutbound(gangnamItem1, "WO-0002", -1, late);
        StockMovement lateSecond = saveFieldOutbound(gangnamItem2, "WO-0002", -1, late);
        StockMovement earlySecond = saveFieldOutbound(gangnamItem2, "WO-0001", -1, early);
        flushAndClear();

        assertThat(listIds(10))
                .containsExactly(lateSecond.getId(), lateFirst.getId(), earlySecond.getId(), earlyFirst.getId());
        assertThat(listIds(3)).containsExactly(lateSecond.getId(), lateFirst.getId(), earlySecond.getId());
    }

    @Test
    @DisplayName("목록의 재고를 함께 가져와 영속성 컨텍스트가 비워진 뒤에도 부품 ID와 부품 코드를 읽는다")
    void fetchesStock() {
        saveFieldOutbound(gangnamItem1, "WO-0001", -1, FROM.plusSeconds(60));
        flushAndClear();

        List<StockMovement> movements = stockMovementRepository.findFieldOutbounds(gangnam.getId(), FROM, TO, 10);
        entityManager.clear();

        assertThat(movements).singleElement().satisfies(movement -> {
            assertThat(movement.getStock().getItemId()).isEqualTo(1L);
            assertThat(movement.getStock().getItemSku()).isEqualTo("SKU-1");
        });
    }

    @Nested
    @DisplayName("부품별 현장 출고 수량 합")
    class QuantitiesByItem {

        private Map<Long, Long> quantities() {
            return stockMovementRepository.sumFieldOutboundQuantitiesByItem(gangnam.getId(), FROM, TO).stream()
                    .collect(Collectors.toMap(ItemOutboundQuantityQueryDto::itemId,
                            ItemOutboundQuantityQueryDto::quantity));
        }

        @Test
        @DisplayName("작업 번호와 관계없이 부품 ID별로 출고 수량을 양수로 더한다")
        void sumsByItem() {
            Instant at = FROM.plusSeconds(3600);
            saveFieldOutbound(gangnamItem1, "WO-0001", -2, at);
            saveFieldOutbound(gangnamItem1, "WO-0002", -3, at.plusSeconds(60));
            saveFieldOutbound(gangnamItem2, "WO-0002", -4, at.plusSeconds(60));
            flushAndClear();

            assertThat(quantities()).isEqualTo(Map.of(1L, 5L, 2L, 4L));
        }

        @Test
        @DisplayName("시작 시각 00:00은 포함하고 다음 날 00:00과 그 이전 시각은 제외한다")
        void includesStartAndExcludesEnd() {
            saveFieldOutbound(gangnamItem1, "WO-START", -1, FROM);
            saveFieldOutbound(gangnamItem1, "WO-LAST", -2, TO.minusSeconds(1));
            saveFieldOutbound(gangnamItem1, "WO-BEFORE", -10, FROM.minusSeconds(1));
            saveFieldOutbound(gangnamItem2, "WO-END", -10, TO);
            flushAndClear();

            assertThat(quantities()).isEqualTo(Map.of(1L, 3L));
        }

        @Test
        @DisplayName("다른 창고의 현장 출고와 원천 유형이 FIELD_OUTBOUND가 아닌 이력은 더하지 않는다")
        void excludesOtherWarehouseAndReferenceTypes() {
            Instant at = FROM.plusSeconds(3600);
            saveFieldOutbound(gangnamItem1, "WO-0001", -1, at);
            saveFieldOutbound(seochoItem1, "WO-0002", -7, at);
            save(movement(gangnamItem1, StockMovementType.OUTBOUND, StockReferenceType.SALES_ORDER, -2), at);
            save(movement(gangnamItem2, StockMovementType.ADJUST, StockReferenceType.MANUAL_ADJUSTMENT, -1), at);
            flushAndClear();

            assertThat(quantities()).isEqualTo(Map.of(1L, 1L));
        }
    }
}
