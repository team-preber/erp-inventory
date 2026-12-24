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
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundLineRequest;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundRequest;
import com.preber.erpinventory.stock.api.dto.response.FieldOutboundLineResponse;
import com.preber.erpinventory.stock.api.dto.response.FieldOutboundResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.fixture.StockFixture;
import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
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
import java.util.List;
import java.util.Map;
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
 * 현장 출고의 재고 차감, 원장 저장, 멱등 재응답, 전체 롤백을 실제 DB로 검증한다.
 * 요청마다 독립된 트랜잭션이 필요하므로 테스트 트랜잭션을 쓰지 않고, 만든 데이터는 테스트마다 직접 지운다.
 */
@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class FieldOutboundServiceTest {

    // 다른 테스트 데이터와 겹치지 않는 부품 ID와 사용자 ID
    private static final AtomicLong IDS = new AtomicLong(700_000 + (System.nanoTime() % 100_000) * 10);

    @Autowired
    private FieldOutboundService fieldOutboundService;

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

    private final List<Long> warehouseIds = new ArrayList<>();
    private final Map<Long, ItemResponse> items = new HashMap<>();
    private Warehouse warehouse;
    private AuthenticatedUser manager;
    private AuthenticatedUser staff;
    private long firstItemId;
    private long secondItemId;

    @BeforeEach
    void setUp() {
        Warehouse supply = saveWarehouse(hq(code(), "서울 권역 창고"));
        warehouse = saveWarehouse(branch(code(), "강남 지점 창고", supply));
        long userId = IDS.incrementAndGet();
        manager = new AuthenticatedUser(userId, Role.BRANCH_MANAGER, warehouse.getId());
        staff = new AuthenticatedUser(userId, Role.BRANCH_STAFF, warehouse.getId());
        firstItemId = IDS.incrementAndGet();
        secondItemId = IDS.incrementAndGet();
        putItem(firstItemId, "브레이크 패드", 38_500L, true);
        putItem(secondItemId, "엔진오일", 12_000L, true);
        saveStock(firstItemId, 12);
        saveStock(secondItemId, 5);

        given(stockItemReader.readItems(anyCollection())).willAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, ItemResponse> found = new HashMap<>();
            for (Long id : ids) {
                if (items.containsKey(id)) {
                    found.put(id, items.get(id));
                }
            }
            return found;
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

    private void saveStock(long itemId, long quantity) {
        stockRepository.save(StockFixture.stock(warehouse, itemId, "SKU-" + itemId, quantity));
    }

    private void putItem(long itemId, String name, Long unitPrice, boolean active) {
        items.put(itemId, new ItemResponse(itemId, "SKU-" + itemId, name, List.of("브레이크"), null, "EA", 5,
                unitPrice, active));
    }

    private static FieldOutboundLineRequest line(long itemId, long quantity) {
        return new FieldOutboundLineRequest(itemId, quantity, StockInputMethod.BARCODE_SCAN);
    }

    private FieldOutboundRequest request(FieldOutboundLineRequest... lines) {
        return new FieldOutboundRequest(FieldOutboundReason.REPAIR, "12가 3456 브레이크 수리", List.of(lines));
    }

    private FieldOutboundRequest twoLines() {
        return request(line(firstItemId, 2), new FieldOutboundLineRequest(secondItemId, 3L, StockInputMethod.MANUAL));
    }

    private long currentQuantity(long itemId) {
        return jdbcTemplate.queryForObject("SELECT current_quantity FROM stocks WHERE warehouse_id = ? AND item_id = ?",
                Long.class, warehouse.getId(), itemId);
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM stock_movements m JOIN stocks s ON s.id = m.stock_id
                WHERE s.warehouse_id = ?
                """, Long.class, warehouse.getId());
    }

    private List<StockMovement> movements() {
        return stockMovementRepository.findAll().stream()
                .filter(movement -> movement.getActorUserId().equals(manager.userId()))
                .toList();
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("새 출고")
    class NewOutbound {

        @Test
        @DisplayName("품목마다 재고를 줄이고 같은 작업 번호의 OUTBOUND 원장을 남긴다")
        void decreasesStocksAndSavesLedger() {
            FieldOutboundResponse response = fieldOutboundService.register(twoLines(), "fo-001", manager);

            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
            assertThat(currentQuantity(secondItemId)).isEqualTo(2);
            assertThat(response.referenceNumber()).matches("WO-\\d{4}-\\d{4,}");
            assertThat(response.warehouseId()).isEqualTo(warehouse.getId());
            assertThat(response.actorUserId()).isEqualTo(manager.userId());
            assertThat(response.reason()).isEqualTo(FieldOutboundReason.REPAIR);
            assertThat(response.memo()).isEqualTo("12가 3456 브레이크 수리");
            assertThat(response.createdAt()).isNotNull();
            assertThat(response.lines()).extracting(FieldOutboundLineResponse::itemId, FieldOutboundLineResponse::itemName,
                            FieldOutboundLineResponse::quantity, FieldOutboundLineResponse::previousQuantity,
                            FieldOutboundLineResponse::newQuantity, FieldOutboundLineResponse::safetyQuantity,
                            FieldOutboundLineResponse::unitPrice, FieldOutboundLineResponse::lineAmount)
                    .containsExactly(
                            tuple(firstItemId, "브레이크 패드", 2L, 12L, 10L, 5L, 38_500L, 77_000L),
                            tuple(secondItemId, "엔진오일", 3L, 5L, 2L, 5L, 12_000L, 36_000L));
            assertThat(response.totalQuantity()).isEqualTo(5);
            assertThat(response.totalAmount()).isEqualTo(113_000L);

            String prefix = "FO:" + manager.userId() + ":fo-001:";
            assertThat(movements()).extracting(StockMovement::getIdempotencyKey, StockMovement::getDeltaQuantity,
                            StockMovement::getInputMethod, StockMovement::getUnitPrice)
                    .containsExactlyInAnyOrder(
                            tuple(prefix + 1, -2L, StockInputMethod.BARCODE_SCAN, 38_500L),
                            tuple(prefix + 2, -3L, StockInputMethod.MANUAL, 12_000L));
            assertThat(movements()).allSatisfy(movement -> {
                assertThat(movement.getMovementType()).isEqualTo(StockMovementType.OUTBOUND);
                assertThat(movement.getReferenceType()).isEqualTo(StockReferenceType.FIELD_OUTBOUND);
                assertThat(movement.getReferenceNumber()).isEqualTo(response.referenceNumber());
                assertThat(movement.getReferenceId()).isNull();
                assertThat(movement.getReferenceLineNumber()).isNull();
                assertThat(movement.getReason()).isEqualTo("REPAIR");
            });
        }

        @Test
        @DisplayName("BRANCH_STAFF에게는 단가, 품목 금액, 총 금액을 비우고 원장에는 단가를 남긴다")
        void hidesAmountsFromStaff() {
            FieldOutboundResponse response = fieldOutboundService.register(twoLines(), "fo-001", staff);

            assertThat(response.totalAmount()).isNull();
            assertThat(response.lines()).allSatisfy(line -> {
                assertThat(line.unitPrice()).isNull();
                assertThat(line.lineAmount()).isNull();
            });
            assertThat(movements()).extracting(StockMovement::getUnitPrice).containsOnly(38_500L, 12_000L);
        }

        @Test
        @DisplayName("작업 번호는 등록마다 새로 발급한다")
        void issuesNewNumberPerRegistration() {
            FieldOutboundResponse first = fieldOutboundService.register(request(line(firstItemId, 1)), "fo-001", manager);
            FieldOutboundResponse second = fieldOutboundService.register(request(line(firstItemId, 1)), "fo-002", manager);

            assertThat(second.referenceNumber()).isNotEqualTo(first.referenceNumber());
            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
        }
    }

    @Nested
    @DisplayName("멱등 재시도")
    class Idempotency {

        @Test
        @DisplayName("같은 키와 같은 내용이면 품목 순서가 달라도 다시 출고하지 않고 처음 결과를 201로 다시 준다")
        void replaysSameRequest() {
            FieldOutboundResponse first = fieldOutboundService.register(twoLines(), "fo-001", manager);
            FieldOutboundRequest reordered = request(
                    new FieldOutboundLineRequest(secondItemId, 3L, StockInputMethod.MANUAL), line(firstItemId, 2));

            FieldOutboundResponse replayed = fieldOutboundService.register(reordered, "fo-001", manager);

            assertThat(replayed).isEqualTo(first);
            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
            assertThat(currentQuantity(secondItemId)).isEqualTo(2);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("재응답의 부품명은 Item에서 다시 읽고 금액은 저장된 단가로 계산한다")
        void replaysWithCurrentItemAndStoredPrice() {
            fieldOutboundService.register(request(line(firstItemId, 2)), "fo-001", manager);
            putItem(firstItemId, "브레이크 패드 (개정)", 99_000L, false);

            FieldOutboundResponse replayed = fieldOutboundService.register(request(line(firstItemId, 2)), "fo-001", manager);

            assertThat(replayed.lines()).singleElement().satisfies(line -> {
                assertThat(line.itemName()).isEqualTo("브레이크 패드 (개정)");
                assertThat(line.unitPrice()).isEqualTo(38_500L);
                assertThat(line.lineAmount()).isEqualTo(77_000L);
            });
            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
        }

        @Test
        @DisplayName("같은 키로 수량, 등록 방식, 메모, 품목 구성이 다르면 IDEMPOTENCY_KEY_REUSED이고 재고를 바꾸지 않는다")
        void rejectsDifferentContent() {
            fieldOutboundService.register(twoLines(), "fo-001", manager);
            List<FieldOutboundRequest> differentRequests = List.of(
                    request(line(firstItemId, 1), new FieldOutboundLineRequest(secondItemId, 3L, StockInputMethod.MANUAL)),
                    request(line(firstItemId, 2), line(secondItemId, 3)),
                    new FieldOutboundRequest(FieldOutboundReason.REPAIR, "다른 메모", twoLines().lines()),
                    new FieldOutboundRequest(FieldOutboundReason.INSPECTION, "12가 3456 브레이크 수리", twoLines().lines()),
                    request(line(firstItemId, 2)));

            for (FieldOutboundRequest different : differentRequests) {
                assertErrorCode(catchThrowable(() -> fieldOutboundService.register(different, "fo-001", manager)),
                        StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
            assertThat(currentQuantity(secondItemId)).isEqualTo(2);
            assertThat(movementCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("다른 사용자가 같은 키를 쓰면 별개의 출고다")
        void separatesKeysPerUser() {
            AuthenticatedUser other = new AuthenticatedUser(IDS.incrementAndGet(), Role.BRANCH_MANAGER, warehouse.getId());

            fieldOutboundService.register(request(line(firstItemId, 1)), "fo-001", manager);
            fieldOutboundService.register(request(line(firstItemId, 1)), "fo-001", other);

            assertThat(currentQuantity(firstItemId)).isEqualTo(10);
        }

        @Test
        @DisplayName("키가 다른 키의 접두어이거나 LIKE 특수 문자를 담아도 각 키의 원장만 비교한다")
        void isolatesOverlappingKeys() {
            FieldOutboundResponse plain = fieldOutboundService.register(
                    request(line(firstItemId, 1), line(secondItemId, 1)), "k", manager);
            fieldOutboundService.register(request(line(firstItemId, 1)), "k:1", manager);
            FieldOutboundResponse wildcard = fieldOutboundService.register(request(line(firstItemId, 1)), "a_c%", manager);
            fieldOutboundService.register(request(line(firstItemId, 1)), "abc%", manager);

            assertThat(fieldOutboundService.register(request(line(firstItemId, 1), line(secondItemId, 1)), "k", manager))
                    .isEqualTo(plain);
            assertThat(fieldOutboundService.register(request(line(firstItemId, 1)), "a_c%", manager))
                    .isEqualTo(wildcard);
            assertThat(currentQuantity(firstItemId)).isEqualTo(8);
            assertThat(movementCount()).isEqualTo(5);
        }
    }

    @Nested
    @DisplayName("가용 재고 부족")
    class Insufficient {

        @Test
        @DisplayName("부족한 품목을 모두 errors에 담아 STOCK_INSUFFICIENT로 막고 아무 재고도 바꾸지 않는다")
        void rejectsAllWhenAnyLineIsShort() {
            long noStockItemId = IDS.incrementAndGet();
            putItem(noStockItemId, "와이퍼", 9_000L, true);
            FieldOutboundRequest request = request(line(firstItemId, 2), line(secondItemId, 6), line(noStockItemId, 1));

            Throwable thrown = catchThrowable(() -> fieldOutboundService.register(request, "fo-001", manager));

            assertThat(thrown).isInstanceOfSatisfying(InsufficientStockException.class, exception -> {
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_INSUFFICIENT);
                assertThat(exception.getErrors()).containsExactly(
                        new FieldErrorResponse("lines[1].quantity", "가용 재고 5개보다 많이 출고할 수 없습니다."),
                        new FieldErrorResponse("lines[2].quantity", "가용 재고 0개보다 많이 출고할 수 없습니다."));
            });
            assertThat(currentQuantity(firstItemId)).isEqualTo(12);
            assertThat(currentQuantity(secondItemId)).isEqualTo(5);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("예약 재고를 뺀 가용 재고로 판단한다")
        void usesAvailableQuantity() {
            jdbcTemplate.update("UPDATE stocks SET reserved_quantity = 10 WHERE warehouse_id = ? AND item_id = ?",
                    warehouse.getId(), firstItemId);

            Throwable thrown = catchThrowable(() ->
                    fieldOutboundService.register(request(line(firstItemId, 3)), "fo-001", manager));

            assertThat(thrown).isInstanceOfSatisfying(InsufficientStockException.class, exception ->
                    assertThat(exception.getErrors()).containsExactly(
                            new FieldErrorResponse("lines[0].quantity", "가용 재고 2개보다 많이 출고할 수 없습니다.")));
            assertThat(fieldOutboundService.register(request(line(firstItemId, 2)), "fo-002", manager)
                    .lines().getFirst().newQuantity()).isEqualTo(10);
        }

        @Test
        @DisplayName("부족으로 실패한 키는 재고를 채운 뒤 같은 키로 다시 보낼 수 있다")
        void allowsRetryAfterFailure() {
            catchThrowable(() -> fieldOutboundService.register(request(line(secondItemId, 6)), "fo-001", manager));
            jdbcTemplate.update("UPDATE stocks SET current_quantity = 6 WHERE warehouse_id = ? AND item_id = ?",
                    warehouse.getId(), secondItemId);

            FieldOutboundResponse response = fieldOutboundService.register(request(line(secondItemId, 6)), "fo-001", manager);

            assertThat(response.lines().getFirst().newQuantity()).isZero();
        }
    }

    @Nested
    @DisplayName("부품과 창고 검증")
    class Validation {

        @Test
        @DisplayName("기타 사유의 메모가 없거나 부품이 중복되면 Item을 부르지 않고 400 오류다")
        void rejectsInvalidRequestBeforeItemCall() {
            FieldOutboundRequest noMemo = new FieldOutboundRequest(FieldOutboundReason.OTHER, " ",
                    List.of(line(firstItemId, 1)));

            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(noMemo, "fo-001", manager)),
                    StockErrorCode.FIELD_OUTBOUND_MEMO_REQUIRED);
            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                            request(line(firstItemId, 1), line(firstItemId, 2)), "fo-001", manager)),
                    StockErrorCode.FIELD_OUTBOUND_ITEM_DUPLICATED);
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("없는 부품은 STOCK_ITEM_NOT_FOUND, 비활성 부품은 STOCK_ITEM_INACTIVE다")
        void rejectsMissingOrInactiveItem() {
            long missingItemId = IDS.incrementAndGet();
            putItem(secondItemId, "엔진오일", 12_000L, false);

            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1), line(missingItemId, 1)), "fo-001", manager)),
                    StockErrorCode.STOCK_ITEM_NOT_FOUND);
            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1), line(secondItemId, 1)), "fo-002", manager)),
                    StockErrorCode.STOCK_ITEM_INACTIVE);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("Item 서비스 장애나 단가 누락이면 ITEM_SERVICE_UNAVAILABLE이고 재고를 바꾸지 않는다")
        void rejectsItemServiceFailure() {
            putItem(secondItemId, "엔진오일", null, true);
            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(secondItemId, 1)), "fo-001", manager)), StockErrorCode.ITEM_SERVICE_UNAVAILABLE);

            given(stockItemReader.readItems(anyCollection()))
                    .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1)), "fo-002", manager)), StockErrorCode.ITEM_SERVICE_UNAVAILABLE);

            assertThat(currentQuantity(firstItemId)).isEqualTo(12);
            assertThat(movementCount()).isZero();
        }

        @Test
        @DisplayName("소속 창고 ID가 없거나 창고가 없으면 BRANCH_WAREHOUSE_NOT_FOUND다")
        void rejectsMissingWarehouse() {
            AuthenticatedUser noClaim = new AuthenticatedUser(manager.userId(), Role.BRANCH_MANAGER, null);
            AuthenticatedUser unknownWarehouse = new AuthenticatedUser(manager.userId(), Role.BRANCH_MANAGER, Long.MAX_VALUE);

            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1)), "fo-001", noClaim)), WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1)), "fo-002", unknownWarehouse)), WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }

        @Test
        @DisplayName("소속 창고가 비활성이면 STOCK_WAREHOUSE_INACTIVE이고 재고를 바꾸지 않는다")
        void rejectsInactiveWarehouse() {
            jdbcTemplate.update("UPDATE warehouses SET active = false WHERE id = ?", warehouse.getId());

            assertErrorCode(catchThrowable(() -> fieldOutboundService.register(
                    request(line(firstItemId, 1)), "fo-001", manager)), StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
            assertThat(currentQuantity(firstItemId)).isEqualTo(12);
        }
    }

    @Test
    @DisplayName("응답 품목은 요청 순서를 따른다")
    void keepsRequestOrder() {
        FieldOutboundResponse response = fieldOutboundService.register(
                request(line(secondItemId, 1), line(firstItemId, 1)), "fo-001", manager);

        assertThat(response.lines()).extracting(FieldOutboundLineResponse::itemId)
                .containsExactly(secondItemId, firstItemId);
    }
}
