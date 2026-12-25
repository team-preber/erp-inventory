package com.preber.erpinventory.stock.application.item;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.ItemCategoryClient;
import com.preber.erpinventory.stock.infra.client.item.ItemClient;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.CategoryResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Item 서비스에서 부품과 분류 정보를 읽는다. 스냅샷에 없는 값(단가, 단위, 분류 경로)과 분류 계층은 원본에서 읽는다.
 * 조회만 하므로 실패해도 되돌릴 원격 작업이 없다. 응답을 받지 못하면 부품이 없다고 가정하지 않고 503으로 막는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockItemReader {

    // 한 번에 보내는 ID 수. 부품 일괄 조회는 상한이 없지만 요청 본문이 너무 커지지 않게 Item의 조회 단위에 맞춰 나눈다.
    private static final int BATCH_SIZE = 1000;

    private final ItemClient itemClient;
    private final ItemCategoryClient itemCategoryClient;

    // 찾은 부품만 담는다. 없는 부품 ID는 결과에 없다.
    public Map<Long, ItemResponse> readItems(Collection<Long> itemIds) {
        List<Long> distinctIds = itemIds.stream().distinct().toList();
        Map<Long, ItemResponse> items = new HashMap<>();
        for (int from = 0; from < distinctIds.size(); from += BATCH_SIZE) {
            List<Long> batch = new ArrayList<>(distinctIds.subList(from, Math.min(from + BATCH_SIZE, distinctIds.size())));
            for (ItemResponse item : requestItems(batch)) {
                items.put(item.id(), item);
            }
        }
        return items;
    }

    public ItemResponse readItem(Long itemId) {
        ItemResponse item = readItems(List.of(itemId)).get(itemId);
        if (item == null) {
            throw new StockException(StockErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return item;
    }

    // 요청한 분류와 그 바로 아래 하위 분류를 함께 담는다. 없는 분류 ID는 결과에 없다.
    public Map<Long, CategoryResponse> readCategoriesWithChildren(Collection<Long> categoryIds) {
        ErpResponse<List<CategoryResponse>> response;
        try {
            response = itemCategoryClient.getCategories(List.copyOf(categoryIds), true);
        } catch (FeignException exception) {
            log.warn("분류 조회에 실패했습니다. categoryIds={}", categoryIds, exception);
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("분류 조회가 차단됐습니다. reason={}", exception.getMessage());
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        List<CategoryResponse> categories = response == null ? null : response.getData();
        if (categories == null) {
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        Map<Long, CategoryResponse> found = new HashMap<>();
        categories.forEach(category -> found.put(category.id(), category));
        return found;
    }

    private List<ItemResponse> requestItems(List<Long> itemIds) {
        ErpResponse<List<ItemResponse>> response;
        try {
            response = itemClient.getItems(new ItemBatchRequest(itemIds));
        } catch (FeignException exception) {
            log.warn("부품 일괄 조회에 실패했습니다. itemIds={}", itemIds, exception);
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("부품 일괄 조회가 차단됐습니다. reason={}", exception.getMessage());
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        if (response == null || response.getData() == null) {
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        return response.getData();
    }

}
