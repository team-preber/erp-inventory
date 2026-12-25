package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stockWithId;
import static com.preber.erpinventory.stock.domain.fixture.StockMovementFixture.withId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptLineRequest;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptMovementResponse;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class PurchaseReceiptServiceTest {

    private static final long ORDER_ID = 501L;
    private static final String ORDER_NUMBER = "PO-2026-0001";
    private static final long ACTOR_ID = 7L;
    private static final String MEMO = "1차 입고";
    private static final Instant APPLIED_AT = Instant.parse("2026-12-16T01:00:00Z");

    @Mock
    private StockRepository stockRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private WarehouseRepository warehouseRepository;

    @Mock
    private StockItemReader stockItemReader;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private PurchaseReceiptService purchaseReceiptService;
    private Warehouse warehouse;

    @BeforeEach
    void setUp() {
        purchaseReceiptService = new PurchaseReceiptService(stockRepository, stockMovementRepository,
                warehouseRepository, stockItemReader, new TransactionTemplate(transactionManager), eventPublisher);
        warehouse = hqWithId(1L, "WH-HQ-001", "서울 창고");
    }

    private static PurchaseReceiptLineRequest line(int lineNumber, long itemId, long quantity) {
        return new PurchaseReceiptLineRequest(lineNumber, itemId, quantity);
    }

    private static PurchaseReceiptRequest request(List<PurchaseReceiptLineRequest> lines) {
        return new PurchaseReceiptRequest(ORDER_ID, ORDER_NUMBER, 1L, ACTOR_ID, MEMO, lines);
    }

    private static PurchaseReceiptRequest twoLines() {
        return request(List.of(line(1, 214L, 200), line(2, 215L, 50)));
    }

    private static ItemResponse item(long id, boolean active) {
        return new ItemResponse(id, "SKU-" + id, "엔진오일", List.of("엔진"), null, "EA", 10, null, active);
    }

    private void givenItems(List<ItemResponse> items) {
        Map<Long, ItemResponse> found = new HashMap<>();
        for (ItemResponse item : items) {
            found.put(item.id(), item);
        }
        given(stockItemReader.readItems(anyCollection())).willReturn(found);
    }

    private void givenNotReceived() {
        given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(List.of());
    }

    // 저장한 원장에 id와 기록 시각을 넣어 돌려준다. 실제 저장처럼 같은 인스턴스를 반환한다.
    private void givenLedgerSaved() {
        AtomicLong ids = new AtomicLong(100);
        given(stockMovementRepository.saveAllAndFlush(anyList())).willAnswer(invocation -> {
            List<StockMovement> movements = invocation.getArgument(0);
            for (StockMovement movement : movements) {
                withId(movement, ids.incrementAndGet(), APPLIED_AT);
            }
            return movements;
        });
    }

    private void givenReadyToApply(List<Stock> lockedStocks) {
        givenNotReceived();
        given(warehouseRepository.findById(1L)).willReturn(Optional.of(warehouse));
        given(stockRepository.findAllForUpdate(eq(1L), anyCollection())).willReturn(lockedStocks);
        givenLedgerSaved();
    }

    // 요청과 같은 값으로 이미 반영된 입고 원장 라인
    private StockMovement ledgerLine(Stock stock, int lineNumber, long quantity, Instant createdAt) {
        StockMovement movement = StockMovement.builder()
                .stock(stock)
                .movementType(StockMovementType.INBOUND)
                .deltaQuantity(quantity)
                .previousQuantity(stock.getCurrentQuantity())
                .referenceType(StockReferenceType.PURCHASE_ORDER)
                .referenceId(ORDER_ID)
                .referenceNumber(ORDER_NUMBER)
                .referenceLineNumber(lineNumber)
                .reason("구매 주문 입고")
                .memo(MEMO)
                .actorUserId(ACTOR_ID)
                .build();
        return withId(movement, (long) lineNumber, createdAt);
    }

    private List<StockMovement> receivedLedger() {
        return List.of(
                ledgerLine(stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1), 1, 200,
                        Instant.parse("2026-12-16T00:59:00Z")),
                ledgerLine(stockWithId(12L, warehouse, 215L, "SKU-215", 0, 0, 0), 2, 50, APPLIED_AT));
    }

    private static DataIntegrityViolationException violationOf(String constraintName) {
        return new DataIntegrityViolationException("duplicate",
                new ConstraintViolationException("duplicate", new SQLException("duplicate"), constraintName));
    }

    private static void assertErrorCode(Throwable thrown, Enum<?> errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("새 입고 반영")
    class Apply {

        @Test
        @DisplayName("모든 라인의 수량을 재고에 더하고 라인마다 INBOUND 원장을 남긴다")
        void appliesAllLinesAndRecordsLedger() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            Stock filter = stockWithId(12L, warehouse, 215L, "SKU-215", 3, 0, 1);
            givenItems(List.of(item(214L, true), item(215L, true)));
            givenReadyToApply(List.of(oil, filter));

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(2, 215L, 50), line(1, 214L, 200))));

            assertThat(oil.getCurrentQuantity()).isEqualTo(212);
            assertThat(filter.getCurrentQuantity()).isEqualTo(53);
            verify(stockMovementRepository).lockPurchaseReceipt(ORDER_ID);

            ArgumentCaptor<List<StockMovement>> saved = ArgumentCaptor.captor();
            verify(stockMovementRepository).saveAllAndFlush(saved.capture());
            assertThat(saved.getValue()).hasSize(2);
            StockMovement first = saved.getValue().getFirst();
            assertThat(first.getStock()).isSameAs(oil);
            assertThat(first.getMovementType()).isEqualTo(StockMovementType.INBOUND);
            assertThat(first.getReferenceType()).isEqualTo(StockReferenceType.PURCHASE_ORDER);
            assertThat(first.getReferenceId()).isEqualTo(ORDER_ID);
            assertThat(first.getReferenceNumber()).isEqualTo(ORDER_NUMBER);
            assertThat(first.getReferenceLineNumber()).isEqualTo(1);
            assertThat(first.getDeltaQuantity()).isEqualTo(200);
            assertThat(first.getPreviousQuantity()).isEqualTo(12);
            assertThat(first.getNewQuantity()).isEqualTo(212);
            assertThat(first.getReason()).isEqualTo("구매 주문 입고");
            assertThat(first.getMemo()).isEqualTo(MEMO);
            assertThat(first.getActorUserId()).isEqualTo(ACTOR_ID);
            assertThat(first.getIdempotencyKey()).isNull();

            assertThat(response.received()).isTrue();
            assertThat(response.purchaseOrderId()).isEqualTo(ORDER_ID);
            assertThat(response.orderNumber()).isEqualTo(ORDER_NUMBER);
            assertThat(response.warehouseId()).isEqualTo(1L);
            assertThat(response.appliedAt()).isEqualTo(APPLIED_AT);
            assertThat(response.movements()).containsExactly(
                    new PurchaseReceiptMovementResponse(1, 214L, 200, 12, 212),
                    new PurchaseReceiptMovementResponse(2, 215L, 50, 3, 53));
        }

        @Test
        @DisplayName("재고 행이 없는 부품은 Item의 부품 코드로 새 재고 행을 만든다")
        void createsStockRowWithItemSku() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            givenItems(List.of(item(214L, true), item(215L, true)));
            givenReadyToApply(List.of(oil));

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(twoLines());

            ArgumentCaptor<Stock> created = ArgumentCaptor.forClass(Stock.class);
            verify(stockRepository).save(created.capture());
            assertThat(created.getValue().getItemId()).isEqualTo(215L);
            assertThat(created.getValue().getItemSku()).isEqualTo("SKU-215");
            assertThat(created.getValue().getWarehouse()).isSameAs(warehouse);
            assertThat(created.getValue().getCurrentQuantity()).isEqualTo(50);
            assertThat(response.movements()).extracting(PurchaseReceiptMovementResponse::previousQuantity)
                    .containsExactly(12L, 0L);
        }

        @Test
        @DisplayName("비활성 부품도 확정된 주문의 입고이므로 반영한다")
        void acceptsInactiveItem() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            givenItems(List.of(item(214L, false)));
            givenReadyToApply(List.of(oil));

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(1, 214L, 200))));

            assertThat(response.received()).isTrue();
            assertThat(oil.getCurrentQuantity()).isEqualTo(212);
        }
    }

    @Nested
    @DisplayName("이미 반영된 주문")
    class Received {

        @Test
        @DisplayName("같은 요청이면 Item을 부르지 않고 저장된 원장으로 같은 응답을 돌려준다")
        void replaysWithoutCallingItem() {
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(receivedLedger());

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(twoLines());

            verifyNoInteractions(stockItemReader, stockRepository, warehouseRepository);
            verify(stockMovementRepository, never()).saveAllAndFlush(anyList());
            assertThat(response).isEqualTo(new PurchaseReceiptResponse(true, ORDER_ID, ORDER_NUMBER, 1L, APPLIED_AT,
                    List.of(new PurchaseReceiptMovementResponse(1, 214L, 200, 12, 212),
                            new PurchaseReceiptMovementResponse(2, 215L, 50, 0, 50))));
        }

        @Test
        @DisplayName("처리자나 메모가 달라도 창고, 부품, 수량이 같으면 이미 반영된 입고로 본다")
        void replaysWhenOnlyActorOrMemoDiffers() {
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(receivedLedger());

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(new PurchaseReceiptRequest(
                    ORDER_ID, ORDER_NUMBER, 1L, 99L, "다른 메모", twoLines().lines()));

            assertThat(response.received()).isTrue();
            verify(stockMovementRepository, never()).saveAllAndFlush(anyList());
        }

        @Test
        @DisplayName("같은 라인의 수량이 다르면 PURCHASE_RECEIPT_MISMATCH다")
        void rejectsDifferentQuantityForReceivedOrder() {
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(List.of(
                    ledgerLine(stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1), 1, 200, APPLIED_AT)));

            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(1, 214L, 150)))));

            assertErrorCode(thrown, StockErrorCode.PURCHASE_RECEIPT_MISMATCH);
            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("원장에 요청 라인 중 일부만 있으면 PURCHASE_RECEIPT_MISMATCH다")
        void rejectsPartialLedger() {
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(List.of(
                    ledgerLine(stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1), 1, 200, APPLIED_AT)));

            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(twoLines()));

            assertErrorCode(thrown, StockErrorCode.PURCHASE_RECEIPT_MISMATCH);
            verifyNoInteractions(stockItemReader);
        }
    }

    @Nested
    @DisplayName("요청 검증")
    class Validation {

        @Test
        @DisplayName("라인 번호가 중복되면 PURCHASE_RECEIPT_LINE_DUPLICATED이고 아무것도 조회하지 않는다")
        void rejectsDuplicateLineNumber() {
            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(1, 214L, 200), line(1, 215L, 50)))));

            assertErrorCode(thrown, StockErrorCode.PURCHASE_RECEIPT_LINE_DUPLICATED);
            verifyNoInteractions(stockMovementRepository, stockItemReader, stockRepository, warehouseRepository);
        }

        @Test
        @DisplayName("부품이 중복되면 PURCHASE_RECEIPT_LINE_DUPLICATED이고 아무것도 조회하지 않는다")
        void rejectsDuplicateItem() {
            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(1, 214L, 200), line(2, 214L, 50)))));

            assertErrorCode(thrown, StockErrorCode.PURCHASE_RECEIPT_LINE_DUPLICATED);
            verifyNoInteractions(stockMovementRepository, stockItemReader, stockRepository, warehouseRepository);
        }

        @Test
        @DisplayName("요청한 부품 중 하나라도 Item에 없으면 STOCK_ITEM_NOT_FOUND이고 재고를 잠그지 않는다")
        void rejectsMissingItem() {
            givenNotReceived();
            givenItems(List.of(item(214L, true)));

            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(twoLines()));

            assertErrorCode(thrown, StockErrorCode.STOCK_ITEM_NOT_FOUND);
            verify(stockMovementRepository, never()).lockPurchaseReceipt(any());
            verifyNoInteractions(stockRepository, warehouseRepository);
        }

        @Test
        @DisplayName("비활성 창고면 STOCK_WAREHOUSE_INACTIVE이고 원장을 남기지 않는다")
        void rejectsInactiveWarehouse() {
            warehouse.changeActive(false);
            givenNotReceived();
            givenItems(List.of(item(214L, true), item(215L, true)));
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(warehouse));

            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(twoLines()));

            assertErrorCode(thrown, StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
            verifyNoInteractions(stockRepository);
            verify(stockMovementRepository, never()).saveAllAndFlush(anyList());
        }
    }

    @Nested
    @DisplayName("동시 요청과의 충돌")
    class Race {

        @Test
        @DisplayName("같은 순간 다른 요청이 재고 행을 먼저 만들면 새 트랜잭션에서 한 번 다시 반영한다")
        void retriesOnceWhenStockRowCreatedConcurrently() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            Stock filter = stockWithId(12L, warehouse, 215L, "SKU-215", 30, 0, 1);
            givenItems(List.of(item(214L, true), item(215L, true)));
            givenNotReceived();
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(warehouse));
            given(stockRepository.findAllForUpdate(eq(1L), anyCollection()))
                    .willReturn(List.of(oil))
                    .willReturn(List.of(oil, filter));
            given(stockRepository.save(any(Stock.class))).willThrow(violationOf("uk_stocks_warehouse_item"));
            givenLedgerSaved();

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(twoLines());

            verify(stockMovementRepository, times(2)).lockPurchaseReceipt(ORDER_ID);
            assertThat(response.movements()).extracting(PurchaseReceiptMovementResponse::newQuantity)
                    .containsExactly(212L, 80L);
        }

        @Test
        @DisplayName("같은 주문의 원장이 먼저 저장되면 새 트랜잭션에서 원장을 읽어 대조한다")
        void replaysWhenLedgerSavedConcurrently() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            Stock filter = stockWithId(12L, warehouse, 215L, "SKU-215", 0, 0, 1);
            givenItems(List.of(item(214L, true), item(215L, true)));
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID))
                    .willReturn(List.of(), List.of(), receivedLedger());
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(warehouse));
            given(stockRepository.findAllForUpdate(eq(1L), anyCollection())).willReturn(List.of(oil, filter));
            given(stockMovementRepository.saveAllAndFlush(anyList()))
                    .willThrow(violationOf("uk_stock_movements_reference_line"));

            PurchaseReceiptResponse response = purchaseReceiptService.applyPurchaseReceipt(twoLines());

            assertThat(response.appliedAt()).isEqualTo(APPLIED_AT);
            assertThat(response.movements()).extracting(PurchaseReceiptMovementResponse::newQuantity)
                    .containsExactly(212L, 50L);
        }

        @Test
        @DisplayName("다른 제약 위반은 그대로 전달한다")
        void rethrowsOtherViolation() {
            Stock oil = stockWithId(11L, warehouse, 214L, "SKU-214", 12, 0, 1);
            givenItems(List.of(item(214L, true)));
            givenNotReceived();
            given(warehouseRepository.findById(1L)).willReturn(Optional.of(warehouse));
            given(stockRepository.findAllForUpdate(eq(1L), anyCollection())).willReturn(List.of(oil));
            DataIntegrityViolationException violation = violationOf("fk_stock_movements_stock_id");
            given(stockMovementRepository.saveAllAndFlush(anyList())).willThrow(violation);

            Throwable thrown = catchThrowable(() -> purchaseReceiptService.applyPurchaseReceipt(
                    request(List.of(line(1, 214L, 200)))));

            assertThat(thrown).isSameAs(violation);
        }
    }

    @Test
    @DisplayName("입고 전 응답은 received=false이고 주문 ID만 담는다")
    void notReceived() {
        PurchaseReceiptResponse response = PurchaseReceiptResponse.notReceived(ORDER_ID);

        assertThat(response).isEqualTo(
                new PurchaseReceiptResponse(false, ORDER_ID, null, null, null, List.of()));
    }

    @Nested
    @DisplayName("입고 결과 조회")
    class GetPurchaseReceipt {

        @Test
        @DisplayName("원장이 없으면 received=false이고 주문 ID만 담으며 예외를 던지지 않는다")
        void returnsNotReceivedWhenNoLedger() {
            given(stockMovementRepository.findPurchaseReceiptMovements(15L)).willReturn(List.of());

            PurchaseReceiptResponse response = purchaseReceiptService.getPurchaseReceipt(15L);

            assertThat(response).isEqualTo(new PurchaseReceiptResponse(false, 15L, null, null, null, List.of()));
            verifyNoInteractions(stockItemReader, stockRepository, warehouseRepository);
        }

        @Test
        @DisplayName("원장이 있으면 입고 반영 응답과 같은 값을 원장으로 다시 만든다")
        void rebuildsResultFromLedger() {
            given(stockMovementRepository.findPurchaseReceiptMovements(ORDER_ID)).willReturn(receivedLedger());

            PurchaseReceiptResponse response = purchaseReceiptService.getPurchaseReceipt(ORDER_ID);

            assertThat(response).isEqualTo(new PurchaseReceiptResponse(true, ORDER_ID, ORDER_NUMBER, 1L, APPLIED_AT,
                    List.of(new PurchaseReceiptMovementResponse(1, 214L, 200, 12, 212),
                            new PurchaseReceiptMovementResponse(2, 215L, 50, 0, 50))));
            verifyNoInteractions(stockItemReader, stockRepository, warehouseRepository);
            verify(stockMovementRepository, never()).saveAllAndFlush(anyList());
        }
    }
}
