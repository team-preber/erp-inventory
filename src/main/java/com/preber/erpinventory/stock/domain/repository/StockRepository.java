package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.Stock;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockRepository extends JpaRepository<Stock, Long>, StockRepositoryCustom {

    Optional<Stock> findByWarehouse_IdAndItemId(Long warehouseId, Long itemId);

    // 여러 재고 행을 함께 잠글 때 요청마다 같은 순서(부품 ID 오름차순)로 잠가 교착을 막는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM Stock s
            WHERE s.warehouse.id = :warehouseId
              AND s.itemId IN :itemIds
            ORDER BY s.itemId
            """)
    List<Stock> findAllForUpdate(@Param("warehouseId") Long warehouseId, @Param("itemIds") Collection<Long> itemIds);

    List<Stock> findAllByWarehouse_IdAndItemIdIn(Long warehouseId, Collection<Long> itemIds);

    List<Stock> findAllByWarehouse_Id(Long warehouseId);
}
