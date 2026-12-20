package com.preber.erpinventory.dashboard.infra.client.item;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.infra.client.item.dto.response.ItemActiveCountResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

/** Item 활성 부품 수 내부 API. 재고용 ItemClient와 빈 이름이 겹치지 않게 contextId를 나눈다. */
@FeignClient(name = "erp-item", contextId = "dashboardItemClient", url = "${erp.clients.item.url}",
        path = "/internal/v1/items")
public interface ItemCountClient {

    @GetMapping("/active-count")
    ErpResponse<ItemActiveCountResponse> countActiveItems();
}
