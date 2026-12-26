package com.preber.erpinventory.stock.application.service;

import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.domain.repository.StockMovementRepository;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 부품 하나의 창고별 재고와 최근 이력을 같은 시점의 데이터로 읽는다.
 * READ COMMITTED는 쿼리마다 최신 커밋을 읽어, 두 쿼리 사이에 입출고가 커밋되면 이력에는 있는데 재고에는 없는 변경이 보인다.
 */
@Component
@RequiredArgsConstructor
public class ItemStockFinder {

    private static final int RECENT_MOVEMENT_LIMIT = 5;

    private final StockRepository stockRepository;
    private final StockMovementRepository stockMovementRepository;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ItemStock find(Long itemId, StockAccessScope scope) {
        List<Stock> stocks = stockRepository.findActiveWarehouseStocksOfItem(itemId, scope.warehouseId());
        List<StockMovement> recentMovements =
                stockMovementRepository.findRecentOfItem(itemId, scope.warehouseId(), RECENT_MOVEMENT_LIMIT);
        return new ItemStock(stocks, recentMovements);
    }

    public record ItemStock(List<Stock> stocks, List<StockMovement> recentMovements) {
    }
}
