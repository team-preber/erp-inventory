package com.preber.erpinventory.stock.domain.fixture;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 테스트용 재고를 만든다.
 * DB에 저장할 재고는 {@link #stock}으로, 저장하지 않는 단위 테스트용 재고는 {@link #stockWithId}로 만든다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StockFixture {

    /** id가 없는 새 재고. 현재고를 바꿀 때는 조정 메서드(adjustTo)를 쓴다. */
    public static Stock stock(Warehouse warehouse, Long itemId, String itemSku) {
        return Stock.builder()
                .warehouse(warehouse)
                .itemId(itemId)
                .itemSku(itemSku)
                .build();
    }

    /** 현재고를 정한 새 재고. 0이면 그대로 둔다. */
    public static Stock stock(Warehouse warehouse, Long itemId, String itemSku, long currentQuantity) {
        Stock stock = stock(warehouse, itemId, itemSku);
        if (currentQuantity != 0) {
            stock.adjustTo(currentQuantity);
        }
        return stock;
    }

    /**
     * id, 버전, 수량을 넣은 단위 테스트용 재고. DB에 저장하지 않는다.
     * 예약 재고는 아직 바꾸는 도메인 메서드가 없어 직접 넣는다.
     */
    public static Stock stockWithId(Long id, Warehouse warehouse, Long itemId, String itemSku,
                                    long currentQuantity, long reservedQuantity, long version) {
        Stock stock = stock(warehouse, itemId, itemSku);
        ReflectionTestUtils.setField(stock, "id", id);
        ReflectionTestUtils.setField(stock, "currentQuantity", currentQuantity);
        ReflectionTestUtils.setField(stock, "reservedQuantity", reservedQuantity);
        ReflectionTestUtils.setField(stock, "version", version);
        return stock;
    }
}
