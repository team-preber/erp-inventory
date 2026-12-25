package com.preber.erpinventory.warehouse.infra.client.procurement;

import com.preber.erpinventory.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

/** ProcurementClient 호출이 실패하거나 차단됐을 때 원래 예외를 그대로 넘긴다. */
@Component
public class ProcurementClientFallbackFactory extends RethrowingFallbackFactory<ProcurementClient> {

    public ProcurementClientFallbackFactory() {
        super(ProcurementClient.class);
    }
}
