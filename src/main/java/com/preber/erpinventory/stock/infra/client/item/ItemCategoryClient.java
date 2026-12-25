package com.preber.erpinventory.stock.infra.client.item;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.CategoryResponse;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

// 부품 클라이언트와 같은 서비스를 부르므로 contextId로 빈 이름을 나눈다.
@FeignClient(name = "erp-item", contextId = "itemCategoryClient", url = "${erp.clients.item.url}",
        path = "/internal/v1/categories", fallbackFactory = ItemCategoryClientFallbackFactory.class)
public interface ItemCategoryClient {

    // categoryIds=1&categoryIds=2처럼 반복 쿼리로 보낸다. 찾은 분류만 오고 없는 ID는 빠진다.
    // includeChildren이 true면 요청한 분류 다음에 바로 아래 하위 분류가 붙어 온다.
    @GetMapping
    ErpResponse<List<CategoryResponse>> getCategories(@RequestParam("categoryIds") List<Long> categoryIds,
                                                      @RequestParam("includeChildren") boolean includeChildren);
}
