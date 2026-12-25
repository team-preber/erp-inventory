package com.preber.erpinventory.stock.application.service;

import com.preber.erpinventory.global.jpa.ConstraintViolations;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptLineRequest;
import com.preber.erpinventory.stock.api.dto.request.PurchaseReceiptRequest;
import com.preber.erpinventory.stock.api.dto.response.PurchaseReceiptResponse;
import com.preber.erpinventory.stock.application.event.StockCreated;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 구매 주문 입고를 재고에 반영한다. 주문의 모든 라인 수량을 납품 창고 재고에 더하고 라인마다 INBOUND 원장을 남긴다.
 * Procurement는 결과가 불분명하면 다시 보내므로, 주문 ID로 이미 반영했는지 확인해 재고를 두 번 늘리지 않는다.
 * 부품 확인은 Item 서비스 호출이므로 트랜잭션 밖에서 먼저 하고, 재고 반영만 TransactionTemplate으로 묶는다.
 */
@Service
@RequiredArgsConstructor
public class PurchaseReceiptService {

    private static final String RECEIPT_REASON = "구매 주문 입고";
    private static final String STOCK_UNIQUE_CONSTRAINT = "uk_stocks_warehouse_item";
    private static final String REFERENCE_LINE_UNIQUE_CONSTRAINT = "uk_stock_movements_reference_line";

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemReader stockItemReader;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public PurchaseReceiptResponse applyPurchaseReceipt(PurchaseReceiptRequest request) {
        validateDistinctLines(request.lines());

        // 재시도는 저장된 원장으로 끝나므로 Item을 부르지 않는다.
        PurchaseReceiptResponse received = transactionTemplate.execute(status -> findReceived(request));
        if (received != null) {
            return received;
        }

        Map<Long, String> itemSkus = readItemSkus(request.lines());
        try {
            return receive(request, itemSkus);
        } catch (DataIntegrityViolationException exception) {
            if (!ConstraintViolations.isViolationOf(exception, STOCK_UNIQUE_CONSTRAINT)) {
                throw exception;
            }
            // 같은 순간 수동 조정이 같은 재고 행을 먼저 만든 경우. 새 트랜잭션에서 그 행을 잠그고 한 번 다시 반영한다.
            return receive(request, itemSkus);
        }
    }

    // 입고 명령(Kafka) 처리용. 재고, 원장, 처리 기록(Inbox), 결과(Outbox)를 함께 커밋하도록 호출한 쪽 트랜잭션에서 실행한다.
    // 전달할 사용자 토큰이 없어 Item을 부를 수 없으므로 부품 코드를 명령으로 받는다.
    // 제약 위반은 여기서 다시 시도하지 않고 던져, 전체를 롤백한 뒤 Kafka 재시도로 처리한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public PurchaseReceiptResponse applyInCurrentTransaction(PurchaseReceiptRequest request,
                                                             Map<Long, String> itemSkus) {
        validateDistinctLines(request.lines());
        return receiveInTransaction(request, itemSkus);
    }

    // 원장이 없으면 예외 없이 received=false로 답한다. Item은 부르지 않는다.
    @Transactional(readOnly = true)
    public PurchaseReceiptResponse getPurchaseReceipt(Long purchaseOrderId) {
        List<StockMovement> movements = stockMovementRepository.findPurchaseReceiptMovements(purchaseOrderId);
        if (movements.isEmpty()) {
            return PurchaseReceiptResponse.notReceived(purchaseOrderId);
        }
        return PurchaseReceiptResponse.of(purchaseOrderId, movements);
    }

    private static void validateDistinctLines(List<PurchaseReceiptLineRequest> lines) {
        Set<Integer> lineNumbers = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        for (PurchaseReceiptLineRequest line : lines) {
            if (!lineNumbers.add(line.lineNumber()) || !itemIds.add(line.itemId())) {
                throw new StockException(StockErrorCode.PURCHASE_RECEIPT_LINE_DUPLICATED);
            }
        }
    }

    // 원장이 없으면 null
    private PurchaseReceiptResponse findReceived(PurchaseReceiptRequest request) {
        List<StockMovement> movements = stockMovementRepository.findPurchaseReceiptMovements(request.purchaseOrderId());
        if (movements.isEmpty()) {
            return null;
        }
        return replay(request, movements);
    }

    // 비활성 부품은 허용한다. 이미 확정된 주문의 입고이기 때문이다.
    private Map<Long, String> readItemSkus(List<PurchaseReceiptLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(PurchaseReceiptLineRequest::itemId).toList();
        Map<Long, ItemResponse> items = stockItemReader.readItems(itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            throw new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        Map<Long, String> itemSkus = new HashMap<>();
        items.forEach((itemId, item) -> itemSkus.put(itemId, item.sku()));
        return itemSkus;
    }

    // 같은 주문의 원장이 먼저 저장돼 UNIQUE 위반이 나면, 롤백된 뒤 새 트랜잭션에서 그 원장을 읽어 대조한다.
    private PurchaseReceiptResponse receive(PurchaseReceiptRequest request, Map<Long, String> itemSkus) {
        try {
            return transactionTemplate.execute(status -> receiveInTransaction(request, itemSkus));
        } catch (DataIntegrityViolationException exception) {
            if (!ConstraintViolations.isViolationOf(exception, REFERENCE_LINE_UNIQUE_CONSTRAINT)) {
                throw exception;
            }
            PurchaseReceiptResponse received = transactionTemplate.execute(status -> findReceived(request));
            if (received == null) {
                throw exception;
            }
            return received;
        }
    }

    private PurchaseReceiptResponse receiveInTransaction(PurchaseReceiptRequest request, Map<Long, String> itemSkus) {
        // 같은 주문의 요청은 여기서 한 줄로 선다. 앞 요청이 커밋한 뒤 들어오면 아래 조회에서 그 원장을 본다.
        stockMovementRepository.lockPurchaseReceipt(request.purchaseOrderId());
        PurchaseReceiptResponse received = findReceived(request);
        if (received != null) {
            return received;
        }

        Warehouse warehouse = warehouseRepository.findById(request.warehouseId())
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        if (!warehouse.isActive()) {
            throw new StockException(StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
        }

        Map<Long, Stock> stocks = lockOrCreateStocks(warehouse, itemSkus, request.lines());
        List<PurchaseReceiptLineRequest> lines = request.lines().stream()
                .sorted(Comparator.comparing(PurchaseReceiptLineRequest::lineNumber))
                .toList();
        List<StockMovement> movements = new ArrayList<>();
        for (PurchaseReceiptLineRequest line : lines) {
            Stock stock = stocks.get(line.itemId());
            long previousQuantity = stock.getCurrentQuantity();
            stock.increase(line.quantity());
            movements.add(StockMovement.builder()
                    .stock(stock)
                    .movementType(StockMovementType.INBOUND)
                    .deltaQuantity(line.quantity())
                    .previousQuantity(previousQuantity)
                    .referenceType(StockReferenceType.PURCHASE_ORDER)
                    .referenceId(request.purchaseOrderId())
                    .referenceNumber(request.orderNumber())
                    .referenceLineNumber(line.lineNumber())
                    .reason(RECEIPT_REASON)
                    .memo(request.receiptMemo())
                    .actorUserId(request.actorUserId())
                    .idempotencyKey(null)
                    .build());
        }
        return PurchaseReceiptResponse.of(request.purchaseOrderId(), stockMovementRepository.saveAllAndFlush(movements));
    }

    // 기존 재고 행은 부품 ID 순으로 잠그고, 없는 행도 부품 ID 순으로 만든다.
    // 다른 주문이 같은 부품들의 새 재고 행을 반대 순서로 만들며 서로 기다리는 교착을 막기 위해서다.
    private Map<Long, Stock> lockOrCreateStocks(Warehouse warehouse, Map<Long, String> itemSkus,
                                                List<PurchaseReceiptLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(PurchaseReceiptLineRequest::itemId).sorted().toList();
        Map<Long, Stock> stocks = new HashMap<>();
        for (Stock stock : stockRepository.findAllForUpdate(warehouse.getId(), itemIds)) {
            stocks.put(stock.getItemId(), stock);
        }
        if (stocks.size() < itemIds.size()) {
            // 새 재고가 커밋되면 캐시한 전사 재고 건수를 지우게 한다.
            eventPublisher.publishEvent(new StockCreated(warehouse.getId()));
        }
        for (Long itemId : itemIds) {
            if (!stocks.containsKey(itemId)) {
                Stock stock = Stock.builder()
                        .warehouse(warehouse)
                        .itemId(itemId)
                        .itemSku(itemSkus.get(itemId))
                        .build();
                stockRepository.save(stock);
                stocks.put(itemId, stock);
            }
        }
        return stocks;
    }

    // 라인 수가 같고, 라인 번호마다 부품과 수량이 같으며, 창고와 주문 번호가 같으면 같은 요청이다.
    // 처리자와 메모는 재고 수량과 관계없고, 다른 담당자가 다시 시도할 수 있으므로 비교하지 않는다.
    // 일부 라인만 있는 원장도 다른 요청으로 본다.
    private static PurchaseReceiptResponse replay(PurchaseReceiptRequest request, List<StockMovement> movements) {
        if (movements.size() != request.lines().size()) {
            throw new StockException(StockErrorCode.PURCHASE_RECEIPT_MISMATCH);
        }
        Map<Integer, StockMovement> byLineNumber = new HashMap<>();
        for (StockMovement movement : movements) {
            byLineNumber.put(movement.getReferenceLineNumber(), movement);
        }
        for (PurchaseReceiptLineRequest line : request.lines()) {
            StockMovement movement = byLineNumber.get(line.lineNumber());
            if (movement == null || !sameLine(movement, line, request)) {
                throw new StockException(StockErrorCode.PURCHASE_RECEIPT_MISMATCH);
            }
        }
        return PurchaseReceiptResponse.of(request.purchaseOrderId(), movements);
    }

    private static boolean sameLine(StockMovement movement, PurchaseReceiptLineRequest line,
                                    PurchaseReceiptRequest request) {
        Stock stock = movement.getStock();
        return stock.getItemId().equals(line.itemId())
                && movement.getDeltaQuantity() == line.quantity()
                && stock.getWarehouse().getId().equals(request.warehouseId())
                && Objects.equals(movement.getReferenceNumber(), request.orderNumber());
    }
}
