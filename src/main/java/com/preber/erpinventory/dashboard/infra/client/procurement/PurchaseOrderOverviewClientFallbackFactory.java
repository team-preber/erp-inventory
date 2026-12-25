package com.preber.erpinventory.dashboard.infra.client.procurement;

import com.preber.erpinventory.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

/** PurchaseOrderOverviewClient 호출이 실패하거나 차단됐을 때 원래 예외를 그대로 넘긴다. */
@Component
public class PurchaseOrderOverviewClientFallbackFactory extends RethrowingFallbackFactory<PurchaseOrderOverviewClient> {

    public PurchaseOrderOverviewClientFallbackFactory() {
        super(PurchaseOrderOverviewClient.class);
    }
}
