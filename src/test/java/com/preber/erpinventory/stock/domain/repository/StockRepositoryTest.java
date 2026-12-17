package com.preber.erpinventory.stock.domain.repository;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.movement;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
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
import java.util.List;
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
import org.springframework.dao.DataIntegrityViolationException;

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
    @DisplayName("범위 창고의 부품 ID별 저장된 부품 코드를 비활성 창고까지 포함해 찾는다")
    void findItemSkus() {
        save(closed, 1L, 0);
        save(closed, 2L, 0);
        save(seoul, 1L, 0);
        flushAndClear();

        assertThat(stockRepository.findItemSkus(closed.getId())).containsExactlyInAnyOrder(
                new StockItemSkuQueryDto(1L, "SKU-1"), new StockItemSkuQueryDto(2L, "SKU-2"));
        assertThat(stockRepository.findItemSkus(null))
                .contains(new StockItemSkuQueryDto(1L, "SKU-1"), new StockItemSkuQueryDto(2L, "SKU-2"))
                .doesNotHaveDuplicates();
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
}
