package com.preber.erpinventory.stock.infra.client.item;

import com.preber.erpinventory.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

/** ItemClient 호출이 실패하거나 차단됐을 때 원래 예외를 그대로 넘긴다. */
@Component
public class ItemClientFallbackFactory extends RethrowingFallbackFactory<ItemClient> {

    public ItemClientFallbackFactory() {
        super(ItemClient.class);
    }
}
