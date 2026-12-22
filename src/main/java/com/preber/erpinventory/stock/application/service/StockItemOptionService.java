package com.preber.erpinventory.stock.application.service;

import com.preber.erpcommon.web.request.PageRequestFactory;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.stock.api.dto.request.StockItemOptionSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionPageResponse;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionResponse;
import com.preber.erpinventory.stock.application.access.StockAccessScope;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionCondition;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionCountQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionSortField;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.CategoryResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 부품 선택 목록. 활성 부품 스냅샷과 창고 재고로 거르고 정렬해 한 페이지만 고른 뒤,
 * 그 페이지의 부품만 Item에서 화면 표시 값을 받는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockItemOptionService {

    private final WarehouseRepository warehouseRepository;
    private final StockRepository stockRepository;
    private final StockItemReader stockItemReader;

    public StockItemOptionPageResponse search(StockItemOptionSearchRequest request, AuthenticatedUser user) {
        // 지점 사용자가 소속 외 창고를 지정하면 창고 존재 여부를 확인하기 전에 403으로 거부한다.
        // 다른 재고 API와 달리 404로 숨기지 않는다. 모든 역할에서 활성 창고만 조회한다.
        Long warehouseId = request.warehouseId();
        if (!StockAccessScope.of(user).canAccess(warehouseId)) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_ACCESS_DENIED);
        }

        warehouseRepository.findById(warehouseId).filter(Warehouse::isActive)
                .orElseThrow(() -> new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

        // 정렬 조건과 화면 페이지는 공통 웹 모듈의 규칙을 적용한다.
        boolean ascending = SortParser.parse(request.sort(), StockItemOptionSortField.class, StockItemOptionSortField.STOCK_RATIO).isAscending();
        PageRequest page = PageRequestFactory.of(request.page(), request.size());
        boolean shortageOnly = Boolean.TRUE.equals(request.shortageOnly());

        StockItemOptionCondition condition = new StockItemOptionCondition(warehouseId, request.keyword(),
                categoryFilterOf(request.rootCategoryId(), request.categoryId()), shortageOnly);

        // 검색 일치 건수와 부족 건수는 부족 필터와 페이징 적용 전의 전체 후보를 기준으로 반환한다.
        StockItemOptionCountQueryDto counts = stockRepository.countItemOptions(condition);
        long total = shortageOnly ? counts.shortageCount() : counts.matchedCount();
        List<StockItemOptionResponse> content = total == 0 ? List.of() : pageOf(condition, ascending, page);

        PageResponse<StockItemOptionResponse> result = PageResponse.from(new PageImpl<>(content, page, total));
        return new StockItemOptionPageResponse(result, counts.matchedCount(), counts.shortageCount());
    }

    private List<StockItemOptionResponse> pageOf(StockItemOptionCondition condition, boolean ascending, PageRequest page) {
        List<StockItemOptionQueryDto> rows = stockRepository.searchItemOptions(condition, ascending, page);
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<Long, ItemResponse> items = stockItemReader.readItems(rows.stream().map(StockItemOptionQueryDto::itemId).toList());
        // 스냅샷에는 있는데 Item에 없는 부품은 표시할 값이 없어 빼고, 원본과 어긋났으므로 로그를 남긴다.
        return rows.stream()
                .filter(row -> {
                    boolean found = items.containsKey(row.itemId());
                    if (!found) {
                        log.warn("부품 선택 목록의 부품을 Item에서 찾지 못했습니다. itemId={}", row.itemId());
                    }
                    return found;
                })
                .map(row -> StockItemOptionResponse.of(row, items.get(row.itemId())))
                .toList();
    }

    // Item 검색과 같은 규칙으로 분류 조건을 확인한다. 대분류는 최상위여야 하고, 분류가 함께 오면 그 대분류에 속해야 한다.
    // 분류가 오면 분류로, 대분류만 오면 대분류로 거르고, Item 검색처럼 거르는 분류의 바로 아래 분류도 함께 넣는다.
    // 분류 계층은 부품 스냅샷에 두지 않으므로 매번 Item에서 받는다. 분류 조건이 없으면 Item을 부르지 않는다.
    private List<Long> categoryFilterOf(Long rootCategoryId, Long categoryId) {
        if (rootCategoryId == null && categoryId == null) {
            return null;
        }

        Map<Long, CategoryResponse> categories = stockItemReader.readCategoriesWithChildren(
                Stream.of(rootCategoryId, categoryId).filter(Objects::nonNull).distinct().toList());

        if (rootCategoryId != null) {
            CategoryResponse root = found(categories, rootCategoryId);
            if (root.parentCategoryId() != null) {
                throw new StockException(StockErrorCode.ITEM_SEARCH_ROOT_NOT_TOP_LEVEL);
            }
        }

        Long filterId = categoryId == null ? rootCategoryId : categoryId;
        CategoryResponse filter = found(categories, filterId);
        if (rootCategoryId != null
                && !rootCategoryId.equals(filter.id())
                && !rootCategoryId.equals(filter.parentCategoryId())) {
            throw new StockException(StockErrorCode.ITEM_SEARCH_CATEGORY_MISMATCH);
        }

        return categories.values().stream()
                .filter(category -> filterId.equals(category.id()) || filterId.equals(category.parentCategoryId()))
                .map(CategoryResponse::id)
                .sorted()
                .toList();
    }

    private static CategoryResponse found(Map<Long, CategoryResponse> categories, Long categoryId) {
        CategoryResponse category = categories.get(categoryId);
        if (category == null) {
            throw new StockException(StockErrorCode.CATEGORY_NOT_FOUND);
        }
        return category;
    }
}
