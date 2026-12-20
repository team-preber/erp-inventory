package com.preber.erpinventory.stock.application.service;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpinventory.global.jpa.ConstraintViolations;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundLineRequest;
import com.preber.erpinventory.stock.api.dto.request.FieldOutboundRequest;
import com.preber.erpinventory.stock.api.dto.response.FieldOutboundResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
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
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 현장 출고 등록. 지점 사용자가 소속 창고에서 정비에 쓴 부품을 한 번에 출고하고 품목마다 OUTBOUND 원장을 남긴다.
 * 한 번의 등록은 작업 번호(WO) 하나를 공유하며, 품목 하나라도 가용 재고가 부족하면 아무것도 반영하지 않는다.
 * 부품 정보는 Item 서비스 호출이므로 트랜잭션 밖에서 먼저 읽고, 재고 차감과 원장 저장만 TransactionTemplate으로 묶는다.
 * 같은 처리자의 같은 Idempotency-Key 재시도는 저장된 원장과 비교해 같으면 다시 출고하지 않고 처음 결과를 돌려준다.
 */
@Service
@RequiredArgsConstructor
public class FieldOutboundService {

    private static final String IDEMPOTENCY_KEY_PREFIX = "FO:";
    private static final String IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT = "uk_stock_movements_idempotency_key";
    private static final char LIKE_ESCAPE = '!';
    private static final String INSUFFICIENT_REASON = "가용 재고 %d개보다 많이 출고할 수 없습니다.";

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemReader stockItemReader;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public FieldOutboundResponse register(FieldOutboundRequest request, String idempotencyKey, AuthenticatedUser user) {
        request.validate();
        Long warehouseId = user.warehouseId();
        if (warehouseId == null) {
            throw new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }
        String keyPrefix = IDEMPOTENCY_KEY_PREFIX + user.userId() + ":" + idempotencyKey + ":";
        boolean amountVisible = !user.branchStaff();

        // 재시도는 저장된 원장과 비교만 하므로 부품 검증 전에 확인한다. 재응답에 필요한 부품 정보만 다시 읽는다.
        List<StockMovement> existing = transactionTemplate.execute(status -> findExisting(keyPrefix));
        if (!existing.isEmpty()) {
            validateSameRequest(existing, request, warehouseId, user.userId());
            return FieldOutboundResponse.of(existing, readItemsForReplay(existing), amountVisible);
        }

        Map<Long, ItemResponse> items = readActiveItems(request.lines());
        try {
            return transactionTemplate.execute(status -> registerInTransaction(
                    request, idempotencyKey, keyPrefix, warehouseId, user.userId(), items, amountVisible));
        } catch (DataIntegrityViolationException exception) {
            // 같은 키의 요청이 원장을 먼저 저장한 경우, 롤백된 뒤 새 트랜잭션에서 그 원장을 읽어 대조한다.
            if (!ConstraintViolations.isViolationOf(exception, IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT)) {
                throw exception;
            }
            return replayAfterRace(request, keyPrefix, warehouseId, user.userId(), items, amountVisible, exception);
        }
    }

    // 없는 부품은 404, 비활성 부품은 409다. 단가가 없으면 원장에 단가를 남길 수 없으므로 Item 응답 이상으로 보고 503이다.
    private Map<Long, ItemResponse> readActiveItems(List<FieldOutboundLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(FieldOutboundLineRequest::itemId).toList();
        Map<Long, ItemResponse> items = stockItemReader.readItems(itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            throw new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        for (Long itemId : itemIds) {
            ItemResponse item = items.get(itemId);
            if (!item.active()) {
                throw new StockException(StockErrorCode.STOCK_ITEM_INACTIVE);
            }
            if (item.unitPrice() == null || item.unitPrice() < 0) {
                throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
            }
        }
        return items;
    }

    private Map<Long, ItemResponse> readItemsForReplay(List<StockMovement> movements) {
        return stockItemReader.readItems(movements.stream().map(movement -> movement.getStock().getItemId()).toList());
    }

    private FieldOutboundResponse registerInTransaction(FieldOutboundRequest request, String idempotencyKey,
                                                        String keyPrefix, Long warehouseId, Long actorUserId,
                                                        Map<Long, ItemResponse> items, boolean amountVisible) {
        // 같은 처리자와 키의 요청은 여기서 한 줄로 선다. 앞 요청이 커밋한 뒤 들어오면 아래 조회에서 그 원장을 본다.
        stockMovementRepository.lockFieldOutbound(actorUserId, idempotencyKey);
        List<StockMovement> existing = findExisting(keyPrefix);
        if (!existing.isEmpty()) {
            validateSameRequest(existing, request, warehouseId, actorUserId);
            return FieldOutboundResponse.of(existing, items, amountVisible);
        }

        Warehouse warehouse = warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND));
        if (!warehouse.isActive()) {
            throw new StockException(StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
        }

        Map<Long, Stock> stocks = lockStocks(warehouseId, request.lines());
        validateAvailable(request.lines(), stocks);

        String referenceNumber = nextFieldOutboundNumber();
        List<StockMovement> movements = new ArrayList<>();
        for (int index = 0; index < request.lines().size(); index++) {
            FieldOutboundLineRequest line = request.lines().get(index);
            Stock stock = stocks.get(line.itemId());
            long previousQuantity = stock.getCurrentQuantity();
            stock.decrease(line.quantity());
            movements.add(StockMovement.builder()
                    .stock(stock)
                    .movementType(StockMovementType.OUTBOUND)
                    .deltaQuantity(-line.quantity())
                    .previousQuantity(previousQuantity)
                    .referenceType(StockReferenceType.FIELD_OUTBOUND)
                    .referenceId(null)
                    .referenceNumber(referenceNumber)
                    .referenceLineNumber(null)
                    .reason(request.reason().name())
                    .memo(request.memo())
                    .inputMethod(line.inputMethod())
                    .unitPrice(items.get(line.itemId()).unitPrice())
                    .actorUserId(actorUserId)
                    .idempotencyKey(keyPrefix + (index + 1))
                    .build());
        }
        return FieldOutboundResponse.of(stockMovementRepository.saveAllAndFlush(movements), items, amountVisible);
    }

    // 여러 재고 행을 부품 ID 오름차순으로 잠근다. 요청마다 같은 순서로 잠가 품목 순서가 다른 요청끼리의 교착을 막는다.
    private Map<Long, Stock> lockStocks(Long warehouseId, List<FieldOutboundLineRequest> lines) {
        List<Long> itemIds = lines.stream().map(FieldOutboundLineRequest::itemId).sorted().toList();
        Map<Long, Stock> stocks = new HashMap<>();
        for (Stock stock : stockRepository.findAllForUpdate(warehouseId, itemIds)) {
            stocks.put(stock.getItemId(), stock);
        }
        return stocks;
    }

    // 모든 품목을 먼저 검사해 부족한 품목을 한 번에 알려 준다. 재고 행이 없으면 가용 재고 0이다.
    private static void validateAvailable(List<FieldOutboundLineRequest> lines, Map<Long, Stock> stocks) {
        List<FieldErrorResponse> errors = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            FieldOutboundLineRequest line = lines.get(index);
            Stock stock = stocks.get(line.itemId());
            long available = stock == null ? 0 : stock.getAvailableQuantity();
            if (line.quantity() > available) {
                errors.add(new FieldErrorResponse("lines[" + index + "].quantity",
                        String.format(Locale.ROOT, INSUFFICIENT_REASON, available)));
            }
        }
        if (!errors.isEmpty()) {
            throw new InsufficientStockException(errors);
        }
    }

    // 동시에 들어온 같은 키의 요청이 먼저 커밋하면 UNIQUE 위반이 날 수 있다. 새 트랜잭션에서 원장을 다시 찾아 있으면 비교하고 없으면 실패한다.
    private FieldOutboundResponse replayAfterRace(FieldOutboundRequest request, String keyPrefix, Long warehouseId,
                                                  Long actorUserId, Map<Long, ItemResponse> items,
                                                  boolean amountVisible, DataIntegrityViolationException failure) {
        List<StockMovement> existing = transactionTemplate.execute(status -> findExisting(keyPrefix));
        if (existing.isEmpty()) {
            throw failure;
        }
        validateSameRequest(existing, request, warehouseId, actorUserId);
        return FieldOutboundResponse.of(existing, items, amountVisible);
    }

    // 키 접두어로 등록한 원장을 품목 순번대로 읽는다. 없으면 빈 목록이다.
    // 처리자의 키가 다른 키의 접두어일 수 있으므로(k와 k:1) 접두어 뒤가 숫자뿐인 원장만 이 키의 것으로 본다.
    private List<StockMovement> findExisting(String keyPrefix) {
        if (!stockMovementRepository.existsByIdempotencyKey(keyPrefix + 1)) {
            return List.of();
        }
        return stockMovementRepository.findFieldOutboundMovementsByKeyPrefix(escapeLike(keyPrefix) + "%").stream()
                .filter(movement -> isSequenceSuffix(movement.getIdempotencyKey().substring(keyPrefix.length())))
                .sorted(Comparator.comparingInt(
                        movement -> Integer.parseInt(movement.getIdempotencyKey().substring(keyPrefix.length()))))
                .toList();
    }

    private static boolean isSequenceSuffix(String suffix) {
        return !suffix.isEmpty() && suffix.length() <= 3 && suffix.chars().allMatch(Character::isDigit);
    }

    private static String escapeLike(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (char character : value.toCharArray()) {
            if (character == LIKE_ESCAPE || character == '%' || character == '_') {
                escaped.append(LIKE_ESCAPE);
            }
            escaped.append(character);
        }
        return escaped.toString();
    }

    // 창고, 처리자, 사유, 메모가 같고, 부품마다 수량과 등록 방식이 같아야 같은 요청이다. 품목 순서는 따지지 않는다.
    private static void validateSameRequest(List<StockMovement> movements, FieldOutboundRequest request,
                                            Long warehouseId, Long actorUserId) {
        if (movements.size() != request.lines().size()) {
            throw new StockException(StockErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        Map<Long, FieldOutboundLineRequest> linesByItemId = new HashMap<>();
        for (FieldOutboundLineRequest line : request.lines()) {
            linesByItemId.put(line.itemId(), line);
        }
        for (StockMovement movement : movements) {
            FieldOutboundLineRequest line = linesByItemId.get(movement.getStock().getItemId());
            if (line == null || !sameLine(movement, line, request, warehouseId, actorUserId)) {
                throw new StockException(StockErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
        }
    }

    private static boolean sameLine(StockMovement movement, FieldOutboundLineRequest line,
                                    FieldOutboundRequest request, Long warehouseId, Long actorUserId) {
        return movement.getStock().getWarehouse().getId().equals(warehouseId)
                && Objects.equals(movement.getActorUserId(), actorUserId)
                && movement.getReason().equals(request.reason().name())
                && Objects.equals(movement.getMemo(), request.memo())
                && -movement.getDeltaQuantity() == line.quantity()
                && movement.getInputMethod() == line.inputMethod();
    }

    // WO-YYYY-NNNN. 연도는 서울 기준이고 일련번호는 연도가 바뀌어도 이어진다. 4자리를 넘으면 자리수를 늘린다.
    private String nextFieldOutboundNumber() {
        int year = BusinessDate.today(clock).getYear();
        return String.format(Locale.ROOT, "WO-%d-%04d", year, stockMovementRepository.nextFieldOutboundNumberSequence());
    }
}
