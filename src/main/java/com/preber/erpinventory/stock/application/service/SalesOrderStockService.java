package com.preber.erpinventory.stock.application.service;

import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockLineRequest;
import com.preber.erpinventory.stock.api.dto.request.SalesOrderStockRequest;
import com.preber.erpinventory.stock.api.dto.response.SalesOrderStockResponse;
import com.preber.erpinventory.stock.application.event.StockCreated;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.model.StockMovementType;
import com.preber.erpinventory.stock.domain.model.StockReferenceType;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.InsufficientStockException;
import com.preber.erpinventory.stock.exception.InsufficientStockException.LineShortage;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 판매 주문 재고 반영. Sales의 승인(출고)과 도착 확인(입고)을 재고에 반영하고 라인마다 원장을 남긴다.
 * Sales는 결과가 불분명하면 같은 본문으로 다시 보내므로, 주문 ID와 방향으로 이미 반영했는지 확인해 재고를 두 번 바꾸지 않는다.
 * 동시 요청 제어(잠금)는 아직 두지 않는다. 겹치면 원장 부분 유니크와 재고 버전이 막는다.
 * API 입고(receive)는 새 재고 행에 부품 코드가 필요해 Item 서비스를 부르므로, 원격 호출을 트랜잭션 밖에서 끝낸 뒤 재고 반영만 TransactionTemplate으로 묶는다.
 * Kafka 명령은 전달할 사용자 토큰이 없어 Item 서비스를 부를 수 없으므로, 입고를 receiveShipped로 반영한다.
 */
@Service
@RequiredArgsConstructor
public class SalesOrderStockService {

    private static final String SHIPMENT_REASON = "판매 주문 출고";
    private static final String RECEIPT_REASON = "판매 주문 입고";

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemReader stockItemReader;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;

    // 출고 창고의 가용 재고에서 모든 라인 수량을 한 번에 뺀다. 한 라인이라도 부족하면 아무것도 반영하지 않는다.
    // 재고 행이 없는 부품은 가용 재고 0으로 보고 부족으로 처리하므로 Item 서비스를 부르지 않는다.
    @Transactional
    public SalesOrderStockResponse ship(SalesOrderStockRequest request) {
        request.validateDistinctLines();
        List<StockMovement> shipped = stockMovementRepository.findSalesOrderMovements(
                request.salesOrderId(), StockMovementType.OUTBOUND);
        if (!shipped.isEmpty()) {
            return replay(request, shipped, StockMovementType.OUTBOUND);
        }

        Warehouse warehouse = findActiveWarehouse(request.warehouseId());
        Map<Long, Stock> stocks = findStocks(warehouse, request.lines());
        validateAvailable(request.lines(), stocks);

        List<StockMovement> movements = new ArrayList<>();
        for (SalesOrderStockLineRequest line : request.lines()) {
            Stock stock = stocks.get(line.itemId());
            long previousQuantity = stock.getCurrentQuantity();
            stock.decrease(line.quantity());
            movements.add(movement(request, line, stock, StockMovementType.OUTBOUND, -line.quantity(),
                    previousQuantity, SHIPMENT_REASON));
        }
        return SalesOrderStockResponse.of(request.salesOrderId(), stockMovementRepository.saveAllAndFlush(movements));
    }

    // 도착 확인한 지점 창고 재고에 모든 라인 수량을 한 번에 더한다. 재고 행이 없는 부품은 새로 만든다.
    // 이미 승인된 주문의 입고이므로 비활성 부품도 반영한다(구매 주문 입고와 같다).
    public SalesOrderStockResponse receive(SalesOrderStockRequest request) {
        request.validateDistinctLines();

        // 재시도는 저장된 원장으로 끝나므로 Item을 부르지 않는다.
        List<StockMovement> received = transactionTemplate.execute(status -> stockMovementRepository
                .findSalesOrderMovements(request.salesOrderId(), StockMovementType.INBOUND));
        if (!received.isEmpty()) {
            return replay(request, received, StockMovementType.INBOUND);
        }

        Map<Long, String> itemSkus = readItemSkus(request.lines());
        return transactionTemplate.execute(status -> receiveInTransaction(request, itemSkus));
    }

    // receive와 같은 입고를 Item 서비스 없이 반영한다. 새 재고 행의 부품 코드는 같은 주문의 출고 원장에서 가져온다.
    // 출고 원장에도 없는 부품이면 STOCK_ITEM_NOT_FOUND다.
    @Transactional
    public SalesOrderStockResponse receiveShipped(SalesOrderStockRequest request) {
        request.validateDistinctLines();
        List<StockMovement> received = stockMovementRepository.findSalesOrderMovements(
                request.salesOrderId(), StockMovementType.INBOUND);
        if (!received.isEmpty()) {
            return replay(request, received, StockMovementType.INBOUND);
        }
        return receiveInTransaction(request, findShippedItemSkus(request.salesOrderId()));
    }

    private SalesOrderStockResponse receiveInTransaction(SalesOrderStockRequest request, Map<Long, String> itemSkus) {
        Warehouse warehouse = findActiveWarehouse(request.warehouseId());
        Map<Long, Stock> stocks = findStocks(warehouse, request.lines());
        if (stocks.size() < request.lines().size()) {
            // 새 재고가 커밋되면 캐시한 전사 재고 건수를 지우게 한다.
            eventPublisher.publishEvent(new StockCreated(warehouse.getId()));
        }

        List<StockMovement> movements = new ArrayList<>();
        for (SalesOrderStockLineRequest line : request.lines()) {
            Stock stock = stocks.computeIfAbsent(line.itemId(),
                    itemId -> createStock(warehouse, itemId, itemSkus.get(itemId)));
            long previousQuantity = stock.getCurrentQuantity();
            stock.increase(line.quantity());
            movements.add(movement(request, line, stock, StockMovementType.INBOUND, line.quantity(),
                    previousQuantity, RECEIPT_REASON));
        }
        return SalesOrderStockResponse.of(request.salesOrderId(), stockMovementRepository.saveAllAndFlush(movements));
    }

    private Stock createStock(Warehouse warehouse, Long itemId, String itemSku) {
        if (itemSku == null) {
            throw new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return stockRepository.save(Stock.builder()
                .warehouse(warehouse)
                .itemId(itemId)
                .itemSku(itemSku)
                .build());
    }

    private Map<Long, String> findShippedItemSkus(Long salesOrderId) {
        Map<Long, String> itemSkus = new HashMap<>();
        for (StockMovement movement : stockMovementRepository.findSalesOrderMovements(
                salesOrderId, StockMovementType.OUTBOUND)) {
            itemSkus.put(movement.getStock().getItemId(), movement.getStock().getItemSku());
        }
        return itemSkus;
    }

    // 없는 부품은 404다. Item 응답을 받지 못하면 StockItemReader가 503으로 막는다.
    private Map<Long, String> readItemSkus(List<SalesOrderStockLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(SalesOrderStockLineRequest::itemId).toList();
        Map<Long, ItemResponse> items = stockItemReader.readItems(itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            throw new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        Map<Long, String> itemSkus = new HashMap<>();
        items.forEach((itemId, item) -> itemSkus.put(itemId, item.sku()));
        return itemSkus;
    }

    private Warehouse findActiveWarehouse(Long warehouseId) {
        Warehouse warehouse = warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        if (!warehouse.isActive()) {
            throw new StockException(StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
        }
        return warehouse;
    }

    private Map<Long, Stock> findStocks(Warehouse warehouse, List<SalesOrderStockLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(SalesOrderStockLineRequest::itemId).toList();
        Map<Long, Stock> stocks = new HashMap<>();
        for (Stock stock : stockRepository.findAllByWarehouse_IdAndItemIdIn(warehouse.getId(), itemIds)) {
            stocks.put(stock.getItemId(), stock);
        }
        return stocks;
    }

    // 모든 라인을 먼저 검사해 부족한 라인을 한 번에 알려 준다. errors의 순번은 요청 라인 순서(0부터)다.
    private static void validateAvailable(List<SalesOrderStockLineRequest> lines, Map<Long, Stock> stocks) {
        List<LineShortage> shortages = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            SalesOrderStockLineRequest line = lines.get(index);
            Stock stock = stocks.get(line.itemId());
            long available = stock == null ? 0 : stock.getAvailableQuantity();
            if (line.quantity() > available) {
                shortages.add(new LineShortage(index, available));
            }
        }
        if (!shortages.isEmpty()) {
            throw new InsufficientStockException(shortages);
        }
    }

    private static StockMovement movement(SalesOrderStockRequest request, SalesOrderStockLineRequest line, Stock stock,
                                          StockMovementType movementType, long deltaQuantity, long previousQuantity,
                                          String reason) {
        return StockMovement.builder()
                .stock(stock)
                .movementType(movementType)
                .deltaQuantity(deltaQuantity)
                .previousQuantity(previousQuantity)
                .referenceType(StockReferenceType.SALES_ORDER)
                .referenceId(request.salesOrderId())
                .referenceNumber(request.orderNumber())
                .referenceLineNumber(line.lineNumber())
                .reason(reason)
                .memo(request.memo())
                .actorUserId(request.actorUserId())
                .idempotencyKey(null)
                .build();
    }

    // 라인 수가 같고, 라인 번호마다 부품과 수량이 같으며, 창고, 처리자, 메모, 주문 번호가 같아야 같은 요청이다.
    // 일부 라인만 있는 원장도 다른 요청으로 본다.
    private static SalesOrderStockResponse replay(SalesOrderStockRequest request, List<StockMovement> movements,
                                                  StockMovementType movementType) {
        if (movements.size() != request.lines().size()) {
            throw new StockException(StockErrorCode.SALES_ORDER_STOCK_MISMATCH);
        }
        Map<Integer, StockMovement> byLineNumber = new HashMap<>();
        for (StockMovement movement : movements) {
            byLineNumber.put(movement.getReferenceLineNumber(), movement);
        }
        for (SalesOrderStockLineRequest line : request.lines()) {
            StockMovement movement = byLineNumber.get(line.lineNumber());
            if (movement == null || !sameLine(movement, line, request, movementType)) {
                throw new StockException(StockErrorCode.SALES_ORDER_STOCK_MISMATCH);
            }
        }
        return SalesOrderStockResponse.of(request.salesOrderId(), movements);
    }

    private static boolean sameLine(StockMovement movement, SalesOrderStockLineRequest line,
                                    SalesOrderStockRequest request, StockMovementType movementType) {
        Stock stock = movement.getStock();
        long expectedDelta = movementType == StockMovementType.OUTBOUND ? -line.quantity() : line.quantity();
        return stock.getItemId().equals(line.itemId())
                && movement.getDeltaQuantity() == expectedDelta
                && stock.getWarehouse().getId().equals(request.warehouseId())
                && Objects.equals(movement.getActorUserId(), request.actorUserId())
                && Objects.equals(movement.getMemo(), request.memo())
                && Objects.equals(movement.getReferenceNumber(), request.orderNumber());
    }
}
