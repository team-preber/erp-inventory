package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 판매 주문 출고, 입고의 재고 반영, 원장 저장, 멱등 재응답, 전체 롤백을 실제 DB로 검증한다.
 * 서비스 트랜잭션이 커밋된 뒤의 상태를 보기 위해 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
class SalesOrderStockServiceTest {

    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 주문 ID
    private static final AtomicLong IDS = new AtomicLong(500_000 + (System.nanoTime() % 100_000) * 10);
    private static final String ORDER_NUMBER = "SO-2026-0001";
    private static final long ACTOR_ID = 7L;

    @Autowired
    private SalesOrderStockService salesOrderStockService;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private StockMovementRepository stockMovementRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> warehouseIds = new ArrayList<>();
    private Warehouse hqWarehouse;
    private Warehouse branchWarehouse;
    private long salesOrderId;
    private long firstItemId;
    private long secondItemId;

    @BeforeEach
    void setUp() {
        hqWarehouse = saveWarehouse(hq(code(), "서울 권역 창고"));
        branchWarehouse = saveWarehouse(branch(code(), "강남 지점 창고", hqWarehouse));
        salesOrderId = IDS.incrementAndGet();
        firstItemId = IDS.incrementAndGet();
        secondItemId = IDS.incrementAndGet();
        saveStock(hqWarehouse, firstItemId, 100);
        saveStock(hqWarehouse, secondItemId, 30);
    }

    @AfterEach
    void tearDown() {
        for (Long id : warehouseIds.reversed()) {
            jdbcTemplate.update("DELETE FROM stock_movements WHERE stock_id IN (SELECT id FROM stocks WHERE warehouse_id = ?)", id);
            jdbcTemplate.update("DELETE FROM stocks WHERE warehouse_id = ?", id);
            jdbcTemplate.update("DELETE FROM warehouses WHERE id = ?", id);
        }
    }

    private static String code() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private Warehouse saveWarehouse(Warehouse warehouse) {
        Warehouse saved = warehouseRepository.save(warehouse);
        warehouseIds.add(saved.getId());
        return saved;
    }

    private void saveStock(Warehouse warehouse, long itemId, long quantity) {
        stockRepository.save(StockFixture.stock(warehouse, itemId, "SKU-" + itemId, quantity));
    }

    private static SalesOrderStockLineRequest line(int lineNumber, long itemId, long quantity) {
        return new SalesOrderStockLineRequest(lineNumber, itemId, quantity);
    }

    private SalesOrderStockRequest request(Warehouse warehouse, String memo, SalesOrderStockLineRequest... lines) {
        return new SalesOrderStockRequest(salesOrderId, ORDER_NUMBER, warehouse.getId(), ACTOR_ID, memo, List.of(lines));
    }

    private SalesOrderStockRequest shipment() {
        return request(hqWarehouse, null, line(2, secondItemId, 10), line(1, firstItemId, 20));
    }

    private long currentQuantity(Warehouse warehouse, long itemId) {
        return jdbcTemplate.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM stock_movements WHERE reference_type = 'SALES_ORDER' AND reference_id = ?",
                Long.class, salesOrderId);
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("출고")
    class Ship {

        @Test
        @DisplayName("모든 라인 수량을 출고 창고 재고에서 빼고 라인마다 OUTBOUND 원장을 남긴다")
        void decreasesStocksAndSavesLedger() {
            SalesOrderStockResponse response = salesOrderStockService.ship(shipment());

            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
            assertThat(currentQuantity(hqWarehouse, secondItemId)).isEqualTo(20);
            assertThat(response.salesOrderId()).isEqualTo(salesOrderId);
            assertThat(response.orderNumber()).isEqualTo(ORDER_NUMBER);
            assertThat(response.warehouseId()).isEqualTo(hqWarehouse.getId());
            assertThat(response.appliedAt()).isNotNull();
            assertThat(response.movements()).containsExactly(
                    new SalesOrderStockMovementResponse(1, firstItemId, -20, 100, 80),
                    new SalesOrderStockMovementResponse(2, secondItemId, -10, 30, 20));

            List<StockMovement> movements =
                    stockMovementRepository.findSalesOrderMovements(salesOrderId, StockMovementType.OUTBOUND);
            assertThat(movements).extracting(StockMovement::getReferenceLineNumber, StockMovement::getDeltaQuantity)
                    .containsExactly(tuple(1, -20L), tuple(2, -10L));
            assertThat(movements).allSatisfy(movement -> {
                assertThat(movement.getReferenceType()).isEqualTo(StockReferenceType.SALES_ORDER);
                assertThat(movement.getReferenceId()).isEqualTo(salesOrderId);
                assertThat(movement.getReferenceNumber()).isEqualTo(ORDER_NUMBER);
                assertThat(movement.getReason()).isEqualTo("판매 주문 출고");
                assertThat(movement.getMemo()).isNull();
                assertThat(movement.getActorUserId()).isEqualTo(ACTOR_ID);
                assertThat(movement.getIdempotencyKey()).isNull();
                assertThat(movement.getInputMethod()).isNull();
                assertThat(movement.getUnitPrice()).isNull();
            });
        }

        @Test
        @DisplayName("같은 주문을 같은 내용으로 다시 보내면 재고를 다시 빼지 않고 처음 결과를 돌려준다")
        void replaysSameRequest() {
            SalesOrderStockResponse first = salesOrderStockService.ship(shipment());

            SalesOrderStockResponse replayed = salesOrderStockService.ship(
                    request(hqWarehouse, null, line(1, firstItemId, 20), line(2, secondItemId, 10)));

            assertThat(replayed).isEqualTo(first);
            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("이미 출고된 주문에 수량, 부품, 라인 수, 창고, 처리자, 주문 번호가 다르면 SALES_ORDER_STOCK_MISMATCH다")
        void rejectsDifferentContent() {
            salesOrderStockService.ship(shipment());
            List<SalesOrderStockRequest> differentRequests = List.of(
                    request(hqWarehouse, null, line(1, firstItemId, 21), line(2, secondItemId, 10)),
                    request(hqWarehouse, null, line(1, secondItemId, 20), line(2, firstItemId, 10)),
                    request(hqWarehouse, null, line(1, firstItemId, 20)),
                    request(branchWarehouse, null, line(1, firstItemId, 20), line(2, secondItemId, 10)),
                    new SalesOrderStockRequest(salesOrderId, ORDER_NUMBER, hqWarehouse.getId(), 8L, null,
                            shipment().lines()),
                    new SalesOrderStockRequest(salesOrderId, "SO-2026-0002", hqWarehouse.getId(), ACTOR_ID, null,
                            shipment().lines()));

            for (SalesOrderStockRequest different : differentRequests) {
                assertErrorCode(catchThrowable(() -> salesOrderStockService.ship(different)),
                        StockErrorCode.SALES_ORDER_STOCK_MISMATCH);
            }
            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("부족한 라인을 모두 errors에 담아 STOCK_INSUFFICIENT로 막고 아무 재고도 바꾸지 않는다")
        void rejectsAllWhenAnyLineIsShort() {
            long noStockItemId = IDS.incrementAndGet();
            jdbcTemplate.update("UPDATE stocks SET reserved_quantity = 5 WHERE warehouse_id = ? AND item_id = ?",
                    hqWarehouse.getId(), secondItemId);
            SalesOrderStockRequest request = request(hqWarehouse, null,
                    line(1, firstItemId, 20), line(2, secondItemId, 26), line(3, noStockItemId, 1));

            Throwable thrown = catchThrowable(() -> salesOrderStockService.ship(request));

            assertThat(thrown).isInstanceOfSatisfying(InsufficientStockException.class, exception -> {
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_INSUFFICIENT);
                assertThat(exception.getErrors()).containsExactly(
                        new FieldErrorResponse("lines[1].quantity", "가용 재고 25개보다 많이 출고할 수 없습니다."),
                        new FieldErrorResponse("lines[2].quantity", "가용 재고 0개보다 많이 출고할 수 없습니다."));
            });
            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(100);
            assertThat(currentQuantity(hqWarehouse, secondItemId)).isEqualTo(30);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("부족으로 실패한 주문은 재고를 채운 뒤 같은 본문으로 다시 출고할 수 있다")
        void allowsRetryAfterInsufficient() {
            SalesOrderStockRequest request = request(hqWarehouse, null, line(1, secondItemId, 40));
            catchThrowable(() -> salesOrderStockService.ship(request));
            jdbcTemplate.update("UPDATE stocks SET current_quantity = 40 WHERE warehouse_id = ? AND item_id = ?",
                    hqWarehouse.getId(), secondItemId);

            SalesOrderStockResponse response = salesOrderStockService.ship(request);

            assertThat(response.movements()).singleElement().satisfies(movement ->
                    assertThat(movement.newQuantity()).isZero());
        }

        @Test
        @DisplayName("라인 번호나 부품이 중복되면 SALES_ORDER_LINE_DUPLICATED이고 재고를 바꾸지 않는다")
        void rejectsDuplicatedLines() {
            assertErrorCode(catchThrowable(() -> salesOrderStockService.ship(
                            request(hqWarehouse, null, line(1, firstItemId, 1), line(2, firstItemId, 1)))),
                    StockErrorCode.SALES_ORDER_LINE_DUPLICATED);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("창고가 없으면 WAREHOUSE_NOT_FOUND, 비활성이면 STOCK_WAREHOUSE_INACTIVE다")
        void rejectsMissingOrInactiveWarehouse() {
            SalesOrderStockRequest unknown = new SalesOrderStockRequest(salesOrderId, ORDER_NUMBER, Long.MAX_VALUE,
                    ACTOR_ID, null, shipment().lines());
            assertErrorCode(catchThrowable(() -> salesOrderStockService.ship(unknown)),
                    WarehouseErrorCode.WAREHOUSE_NOT_FOUND);

            jdbcTemplate.update("UPDATE warehouses SET active = false WHERE id = ?", hqWarehouse.getId());
            assertErrorCode(catchThrowable(() -> salesOrderStockService.ship(shipment())),
                    StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
            assertThat(movementCount()).isZero();
        }
    }
}
