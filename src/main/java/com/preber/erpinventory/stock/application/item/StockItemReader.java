package com.preber.erpinventory.stock.application.item;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.ItemClient;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemInternalSearchResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import feign.FeignException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Item 서비스에서 부품 정보를 읽는다. 재고 DB는 부품명과 안전재고를 저장하지 않는다.
 * 조회만 하므로 실패해도 되돌릴 원격 작업이 없다. 응답을 받지 못하면 부품이 없다고 가정하지 않고 503으로 막는다.
 * 내부 검색의 분류 오류(400, 404)는 사용자가 고칠 수 있는 조건이므로 같은 재고 오류 코드로 바꿔 전달한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockItemReader {

    // 한 번에 보내는 ID 수. 부품 일괄 조회는 상한이 없지만 요청 본문이 너무 커지지 않게 Item의 조회 단위에 맞춰 나눈다.
    private static final int BATCH_SIZE = 1000;

    private final ItemClient itemClient;
    private final JsonMapper jsonMapper;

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

    // 전체 후보의 재고를 비교한 뒤 화면용 페이지를 나누므로 Item은 조건에 맞는 활성 부품 전체를 한 번에 준다.
    public List<ItemInternalSearchResponse> searchActiveItems(String keyword, Long rootCategoryId, Long categoryId) {
        ErpResponse<List<ItemInternalSearchResponse>> response;
        try {
            response = itemClient.searchItems(keyword, rootCategoryId, categoryId);
        } catch (FeignException exception) {
            StockErrorCode errorCode = searchErrorCodeOf(exception);
            if (errorCode == StockErrorCode.ITEM_SERVICE_UNAVAILABLE) {
                log.warn("부품 선택 목록 검색에 실패했습니다.", exception);
            }
            throw new StockException(errorCode);
        }
        List<ItemInternalSearchResponse> items = response == null ? null : response.getData();
        if (items == null) {
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        return items;
    }

    private List<ItemResponse> requestItems(List<Long> itemIds) {
        ErpResponse<List<ItemResponse>> response;
        try {
            response = itemClient.getItems(new ItemBatchRequest(itemIds));
        } catch (FeignException exception) {
            log.warn("부품 일괄 조회에 실패했습니다. itemIds={}", itemIds, exception);
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        if (response == null || response.getData() == null) {
            throw new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
        return response.getData();
    }

    private StockErrorCode searchErrorCodeOf(FeignException exception) {
        if (exception.status() != 400 && exception.status() != 404) {
            return StockErrorCode.ITEM_SERVICE_UNAVAILABLE;
        }
        try {
            String code = jsonMapper.readTree(exception.contentUTF8()).path("code").stringValue("");
            StockErrorCode errorCode = switch (code) {
                case "CATEGORY_NOT_FOUND" -> StockErrorCode.CATEGORY_NOT_FOUND;
                case "ITEM_SEARCH_ROOT_NOT_TOP_LEVEL" -> StockErrorCode.ITEM_SEARCH_ROOT_NOT_TOP_LEVEL;
                case "ITEM_SEARCH_CATEGORY_MISMATCH" -> StockErrorCode.ITEM_SEARCH_CATEGORY_MISMATCH;
                default -> StockErrorCode.ITEM_SERVICE_UNAVAILABLE;
            };
            if (errorCode.getStatus().value() == exception.status()) {
                return errorCode;
            }
        } catch (JacksonException ignored) {
            return StockErrorCode.ITEM_SERVICE_UNAVAILABLE;
        }
        return StockErrorCode.ITEM_SERVICE_UNAVAILABLE;
    }
}
