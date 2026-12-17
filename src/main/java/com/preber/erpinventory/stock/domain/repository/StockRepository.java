package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.Stock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockRepository extends JpaRepository<Stock, Long>, StockRepositoryCustom {

    Optional<Stock> findByWarehouse_IdAndItemId(Long warehouseId, Long itemId);

    List<Stock> findAllByWarehouse_IdAndItemIdIn(Long warehouseId, Collection<Long> itemIds);
}
