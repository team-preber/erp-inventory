package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branch;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 판매 주문 출고, 입고의 재고 반영, 원장 저장, 멱등 재응답, 전체 롤백을 실제 DB로 검증한다.
 * 서비스 트랜잭션이 커밋된 뒤의 상태를 보기 위해 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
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

    @MockitoBean
    private StockItemReader stockItemReader;

    private final Set<Long> missingItemIds = new HashSet<>();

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

        // 없는 부품으로 지정한 ID만 빼고, 비활성 부품으로 돌려준다(입고는 비활성 부품도 반영한다).
        given(stockItemReader.readItems(anyCollection())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, ItemResponse> items = new HashMap<>();
            for (Long id : ids) {
                if (!missingItemIds.contains(id)) {
                    items.put(id, new ItemResponse(id, "SKU-" + id, "부품" + id, List.of("엔진"), null, "EA", 5,
                            1_000L, false));
                }
            }
            return items;
        });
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

    @Nested
    @DisplayName("입고")
    class Receive {

        private SalesOrderStockRequest receipt() {
            return request(branchWarehouse, "박스 1개 파손", line(2, secondItemId, 10), line(1, firstItemId, 20));
        }

        @Test
        @DisplayName("지점 창고에 재고 행이 없으면 만들고, 있으면 더해 라인마다 INBOUND 원장과 도착 메모를 남긴다")
        void increasesStocksAndSavesLedger() {
            saveStock(branchWarehouse, secondItemId, 3);

            SalesOrderStockResponse response = salesOrderStockService.receive(receipt());

            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
            assertThat(currentQuantity(branchWarehouse, secondItemId)).isEqualTo(13);
            assertThat(jdbcTemplate.queryForObject("SELECT item_sku FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                    String.class, branchWarehouse.getId(), firstItemId)).isEqualTo("SKU-" + firstItemId);
            assertThat(response.warehouseId()).isEqualTo(branchWarehouse.getId());
            assertThat(response.movements()).containsExactly(
                    new SalesOrderStockMovementResponse(1, firstItemId, 20, 0, 20),
                    new SalesOrderStockMovementResponse(2, secondItemId, 10, 3, 13));
            assertThat(stockMovementRepository.findSalesOrderMovements(salesOrderId, StockMovementType.INBOUND))
                    .hasSize(2)
                    .allSatisfy(movement -> {
                        assertThat(movement.getReason()).isEqualTo("판매 주문 입고");
                        assertThat(movement.getMemo()).isEqualTo("박스 1개 파손");
                        assertThat(movement.getReferenceNumber()).isEqualTo(ORDER_NUMBER);
                        assertThat(movement.getIdempotencyKey()).isNull();
                    });
            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(100);
        }

        @Test
        @DisplayName("같은 주문의 출고와 입고는 방향이 달라 각각 한 번씩 반영된다")
        void keepsShipmentAndReceiptSeparate() {
            salesOrderStockService.ship(shipment());
            salesOrderStockService.receive(receipt());

            assertThat(currentQuantity(hqWarehouse, firstItemId)).isEqualTo(80);
            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
            assertThat(movementCount()).isEqualTo(4);
        }

        @Test
        @DisplayName("같은 주문을 같은 내용으로 다시 보내면 Item을 부르지 않고 처음 결과를 돌려준다")
        void replaysSameRequestWithoutItemCall() {
            SalesOrderStockResponse first = salesOrderStockService.receive(receipt());
            missingItemIds.add(firstItemId);

            SalesOrderStockResponse replayed = salesOrderStockService.receive(receipt());

            assertThat(replayed).isEqualTo(first);
            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("이미 입고된 주문에 수량이나 도착 메모가 다르면 SALES_ORDER_STOCK_MISMATCH다")
        void rejectsDifferentContent() {
            salesOrderStockService.receive(receipt());

            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(
                            request(branchWarehouse, "박스 1개 파손", line(1, firstItemId, 21), line(2, secondItemId, 10)))),
                    StockErrorCode.SALES_ORDER_STOCK_MISMATCH);
            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(
                            request(branchWarehouse, null, line(1, firstItemId, 20), line(2, secondItemId, 10)))),
                    StockErrorCode.SALES_ORDER_STOCK_MISMATCH);
            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
        }

        @Test
        @DisplayName("Item에 없는 부품은 STOCK_ITEM_NOT_FOUND이고 재고를 바꾸지 않는다")
        void rejectsMissingItem() {
            missingItemIds.add(secondItemId);

            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(receipt())),
                    StockErrorCode.STOCK_ITEM_NOT_FOUND);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("Item 서비스 장애면 ITEM_SERVICE_UNAVAILABLE이고 재고를 바꾸지 않는다")
        void rejectsItemServiceFailure() {
            given(stockItemReader.readItems(anyCollection()))
                    .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));

            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(receipt())),
                    StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("반영 후 재고가 범위를 넘으면 STOCK_QUANTITY_OUT_OF_RANGE이고 앞 라인도 롤백한다")
        void rollsBackOnOverflow() {
            saveStock(branchWarehouse, secondItemId, Long.MAX_VALUE - 5);

            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(request(branchWarehouse, null,
                            line(1, firstItemId, 20), line(2, secondItemId, 10)))),
                    StockErrorCode.STOCK_QUANTITY_OUT_OF_RANGE);
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                    Long.class, branchWarehouse.getId(), firstItemId)).isZero();
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("라인 중복, 창고 없음, 비활성 창고는 각 오류이고 중복은 Item을 부르지 않는다")
        void rejectsInvalidRequestAndWarehouse() {
            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(
                            request(branchWarehouse, null, line(1, firstItemId, 1), line(1, secondItemId, 1)))),
                    StockErrorCode.SALES_ORDER_LINE_DUPLICATED);
            verifyNoInteractions(stockItemReader);

            SalesOrderStockRequest unknown = new SalesOrderStockRequest(salesOrderId, ORDER_NUMBER, Long.MAX_VALUE,
                    ACTOR_ID, null, receipt().lines());
            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(unknown)),
                    WarehouseErrorCode.WAREHOUSE_NOT_FOUND);

            jdbcTemplate.update("UPDATE warehouses SET active = false WHERE id = ?", branchWarehouse.getId());
            assertErrorCode(catchThrowable(() -> salesOrderStockService.receive(receipt())),
                    StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
            assertThat(movementCount()).isZero();
        }
    }

    @Nested
    @DisplayName("Kafka 명령의 입고")
    class ReceiveShipped {

        private SalesOrderStockRequest receipt() {
            return request(branchWarehouse, "박스 1개 파손", line(2, secondItemId, 10), line(1, firstItemId, 20));
        }

        @Test
        @DisplayName("Item을 부르지 않고 출고 원장의 부품 코드로 지점 재고 행을 만들어 더한다")
        void usesShippedItemSku() {
            salesOrderStockService.ship(shipment());

            SalesOrderStockResponse response = salesOrderStockService.receiveShipped(receipt());

            assertThat(response.movements()).containsExactly(
                    new SalesOrderStockMovementResponse(1, firstItemId, 20, 0, 20),
                    new SalesOrderStockMovementResponse(2, secondItemId, 10, 0, 10));
            assertThat(jdbcTemplate.queryForList("SELECT item_sku FROM stocks WHERE warehouse_id = ? ORDER BY item_id",
                    String.class, branchWarehouse.getId()))
                    .containsExactly("SKU-" + firstItemId, "SKU-" + secondItemId);
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("API로 이미 입고한 주문이면 재고를 다시 더하지 않고 처음 결과를 돌려준다")
        void replaysReceiptAppliedByApi() {
            SalesOrderStockResponse first = salesOrderStockService.receive(receipt());

            assertThat(salesOrderStockService.receiveShipped(receipt())).isEqualTo(first);
            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(20);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("출고 원장이 없어도 지점에 재고 행이 있는 부품은 더한다")
        void addsToExistingStockWithoutShipment() {
            saveStock(branchWarehouse, firstItemId, 3);

            salesOrderStockService.receiveShipped(request(branchWarehouse, null, line(1, firstItemId, 20)));

            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(23);
        }

        @Test
        @DisplayName("재고 행도 출고 원장도 없는 부품은 STOCK_ITEM_NOT_FOUND이고 앞 라인도 롤백한다")
        void rejectsUnknownItem() {
            saveStock(branchWarehouse, firstItemId, 3);

            assertErrorCode(catchThrowable(() -> salesOrderStockService.receiveShipped(
                            request(branchWarehouse, null, line(1, firstItemId, 20), line(2, secondItemId, 10)))),
                    StockErrorCode.STOCK_ITEM_NOT_FOUND);
            assertThat(currentQuantity(branchWarehouse, firstItemId)).isEqualTo(3);
            assertThat(movementCount()).isZero();
        }
    }
}
