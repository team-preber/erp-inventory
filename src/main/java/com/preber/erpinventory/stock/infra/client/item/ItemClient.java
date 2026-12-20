package com.preber.erpinventory.stock.infra.client.item;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemInternalSearchResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "erp-item", url = "${erp.clients.item.url}", path = "/internal/v1/items")
public interface ItemClient {

    // 활성 부품 검색. 조건에 맞는 부품 전체가 부품 코드 오름차순으로 페이지 없이 온다.
    @GetMapping
    ErpResponse<List<ItemInternalSearchResponse>> searchItems(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "rootCategoryId", required = false) Long rootCategoryId,
            @RequestParam(value = "categoryId", required = false) Long categoryId);

    // 부품 일괄 조회. 찾은 부품만 요청한 ID 순서로 오고, 없는 ID는 빠진다.
    @PostMapping("/batch")
    ErpResponse<List<ItemResponse>> getItems(@RequestBody ItemBatchRequest request);
}
