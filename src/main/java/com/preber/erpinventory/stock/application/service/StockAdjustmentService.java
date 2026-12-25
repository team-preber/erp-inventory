package com.preber.erpinventory.stock.application.service;

import com.preber.erpinventory.global.jpa.ConstraintViolations;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.time.BusinessDate;
import com.preber.erpinventory.stock.api.dto.request.StockAdjustmentRequest;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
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
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 수동 재고 조정. 재고 변경과 ADJUST 원장 저장을 하나의 로컬 트랜잭션에서 처리한다.
 * 부품 정보는 Item 서비스 호출이므로 트랜잭션 밖에서 먼저 읽고, 재고 변경만 TransactionTemplate으로 묶는다.
 * 같은 Idempotency-Key 재시도는 저장된 원장과 비교해 같으면 다시 조정하지 않고 최신 재고 요약을 돌려준다.
 */
@Service
@RequiredArgsConstructor
public class StockAdjustmentService {

    private static final String IDEMPOTENCY_KEY_PREFIX = "ADJ:";
    private static final String STOCK_UNIQUE_CONSTRAINT = "uk_stocks_warehouse_item";
    private static final String IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT = "uk_stock_movements_idempotency_key";

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemReader stockItemReader;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public StockSummaryResponse adjust(StockAdjustmentRequest request, String idempotencyKey, AuthenticatedUser user) {
        request.adjustmentType().validateQuantity(request.quantity());
        request.reason().validateMemo(request.memo());
        ItemResponse item = stockItemReader.readItem(request.itemId());
        String ledgerKey = IDEMPOTENCY_KEY_PREFIX + idempotencyKey;

        // TransactionTemplate으로 Item 호출을 트랜잭션 밖에서 끝낸 뒤 재고 변경과 원장 저장을 한 트랜잭션으로 묶는다.
        // 충돌로 재고 조정이 롤백되면 새 트랜잭션에서 같은 키의 원장을 확인한다.
        try {
            return transactionTemplate.execute(status -> adjustInTransaction(request, ledgerKey, user.userId(), item));
        } catch (DataIntegrityViolationException exception) {
            // 같은 키의 요청이 원장을 먼저 저장한 경우, 처리 결과를 확인한다.
            if (ConstraintViolations.isViolationOf(exception, IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT)) {
                return replayAfterRace(request, ledgerKey, user.userId(), item, () -> exception);
            }
            // 같은 창고와 부품의 재고 행이 먼저 생성된 경우, 같은 키의 원장이 없으면 버전 충돌로 처리한다.
            if (ConstraintViolations.isViolationOf(exception, STOCK_UNIQUE_CONSTRAINT)) {
                return replayAfterRace(request, ledgerKey, user.userId(), item, StockAdjustmentService::versionConflict);
            }
            throw exception;
        } catch (OptimisticLockingFailureException exception) {
            // 버전 검사 뒤 다른 요청이 먼저 재고를 변경하면 JPA가 저장 시점에 버전 충돌을 감지한다.
            return replayAfterRace(request, ledgerKey, user.userId(), item, StockAdjustmentService::versionConflict);
        } catch (StockException exception) { // 원장 조회 직후 같은 키의 요청이 먼저 커밋하면, 저장 전 재고 버전 검사에서 충돌 가능
            // 버전 충돌 외의 업무 오류는 원장 재확인 없이 그대로 전달한다.
            if (exception.getErrorCode() != StockErrorCode.STOCK_VERSION_CONFLICT) {
                throw exception;
            }

            // 롤백 후 새 트랜잭션에서 같은 키의 원장을 다시 확인한다.
            // 이미 처리한 요청이면 최신 재고를 반환하고, 원장이 없으면 원래 충돌을 전달한다.
            return replayAfterRace(request, ledgerKey, user.userId(), item, () -> exception);
        }
    }

    private static StockException versionConflict() {
        return new StockException(StockErrorCode.STOCK_VERSION_CONFLICT);
    }

    // 기존 원장 확인을 버전, 현재고 검사보다 먼저 한다. 재시도는 그 사이 재고가 바뀌어도 같은 결과로 인정해야 하기 때문이다.
    private StockSummaryResponse adjustInTransaction(StockAdjustmentRequest request, String ledgerKey,
                                                     Long actorUserId, ItemResponse item) {
        StockMovement existingMovement = stockMovementRepository.findWithStockByIdempotencyKey(ledgerKey).orElse(null);

        if (existingMovement != null) {
            return replay(existingMovement, request, actorUserId, item);
        }
        if (!item.active()) {
            throw new StockException(StockErrorCode.STOCK_ITEM_INACTIVE);
        }
        Warehouse warehouse = warehouseRepository.findById(request.warehouseId())
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        if (!warehouse.isActive()) {
            throw new StockException(StockErrorCode.STOCK_WAREHOUSE_INACTIVE);
        }

        Stock stock = findOrCreateStock(warehouse, item, request.version());
        long previousQuantity = stock.getCurrentQuantity();
        stock.adjustTo(request.adjustmentType().apply(previousQuantity, request.quantity()));
        stockRepository.saveAndFlush(stock);

        StockMovement movement = StockMovement.builder()
                .stock(stock)
                .movementType(StockMovementType.ADJUST)
                .deltaQuantity(stock.getCurrentQuantity() - previousQuantity)
                .previousQuantity(previousQuantity)
                .referenceType(StockReferenceType.MANUAL_ADJUSTMENT)
                .referenceNumber(nextAdjustmentNumber())
                .reason(request.reason().name())
                .memo(request.memo())
                .actorUserId(actorUserId)
                .idempotencyKey(ledgerKey)
                .build();
        stockMovementRepository.saveAndFlush(movement);

        return StockSummaryResponse.of(stock, item, movement.getCreatedAt());
    }

    // 재고 행이 없으면 버전 없이(null) 요청해야 하고, 조정 결과가 양수일 때만 새로 만든다(0이면 변화 없음으로 막힌다).
    // 같은 부품과 창고의 재고 행을 동시에 만들면 늦은 쪽은 UNIQUE 위반으로 충돌(409)이 된다.
    private Stock findOrCreateStock(Warehouse warehouse, ItemResponse item, Long version) {
        Stock stock = stockRepository.findByWarehouse_IdAndItemId(warehouse.getId(), item.id()).orElse(null);
        if (stock == null) {
            if (version != null) {
                throw new StockException(StockErrorCode.STOCK_VERSION_CONFLICT);
            }
            // 새 재고가 커밋되면 캐시한 전사 재고 건수를 지우게 한다.
            eventPublisher.publishEvent(new StockCreated(warehouse.getId()));
            return Stock.builder()
                    .warehouse(warehouse)
                    .itemId(item.id())
                    .itemSku(item.sku())
                    .build();
        }
        stock.validateVersion(version);
        return stock;
    }

    // 동시에 들어온 다른 요청이 먼저 커밋해 UNIQUE 위반이나 버전 충돌이 날 수 있다.
    // 같은 키의 요청이 먼저 커밋했을 수 있으므로, 롤백된 뒤 새 트랜잭션에서 원장을 다시 찾아 있으면 비교하고 없으면 실패한다.
    private StockSummaryResponse replayAfterRace(StockAdjustmentRequest request, String ledgerKey, Long actorUserId,
                                                 ItemResponse item, Supplier<RuntimeException> failure) {
        return transactionTemplate.execute(status -> stockMovementRepository.findWithStockByIdempotencyKey(ledgerKey)
                .map(movement -> replay(movement, request, actorUserId, item))
                .orElseThrow(failure));
    }

    // 처리자, 창고, 부품, 사유, 메모와 함께, 요청을 기존 원장의 변경 전 수량에 적용한 결과가 같아야 같은 요청이다.
    // 조정 방식과 버전은 원장에 남기지 않으므로 같은 효과의 다른 방식까지 구분하지는 않는다.
    private StockSummaryResponse replay(StockMovement movement, StockAdjustmentRequest request, Long actorUserId,
                                        ItemResponse item) {
        Stock stock = movement.getStock();

        boolean sameRequest = movement.getMovementType() == StockMovementType.ADJUST
                && Objects.equals(movement.getActorUserId(), actorUserId)
                && stock.getWarehouse().getId().equals(request.warehouseId())
                && stock.getItemId().equals(request.itemId())
                && movement.getReason().equals(request.reason().name())
                && Objects.equals(movement.getMemo(), request.memo())
                && movement.getNewQuantity() == requestedQuantityOf(movement, request);

        if (!sameRequest) {
            throw new StockException(StockErrorCode.IDEMPOTENCY_KEY_REUSED);
        }

        return StockSummaryResponse.of(stock, item, stockMovementRepository.findLastAdjustedAt(stock.getId()));
    }

    // 범위를 벗어나는 결과는 기존 원장과 같을 수 없으므로 다른 요청으로 본다.
    private static long requestedQuantityOf(StockMovement movement, StockAdjustmentRequest request) {
        try {
            return request.adjustmentType().apply(movement.getPreviousQuantity(), request.quantity());
        } catch (StockException exception) {
            throw new StockException(StockErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
    }

    // ADJ-YYYY-NNNN. 연도는 서울 기준이고 일련번호는 연도가 바뀌어도 이어진다. 4자리를 넘으면 자리수를 늘린다.
    private String nextAdjustmentNumber() {
        int year = BusinessDate.today(clock).getYear();
        return String.format(Locale.ROOT, "ADJ-%d-%04d", year, stockMovementRepository.nextAdjustmentNumberSequence());
    }
}
