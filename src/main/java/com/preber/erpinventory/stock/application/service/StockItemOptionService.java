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
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionSortField;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemInternalSearchResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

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

        // 재고 비율로 정렬하기 위해 Item에서 검색 조건에 맞는 활성 부품 후보를 모두 조회한다.
        List<ItemInternalSearchResponse> items = stockItemReader.searchActiveItems(
                request.keyword(), request.rootCategoryId(), request.categoryId());

        if (items.isEmpty()) {
            return new StockItemOptionPageResponse(PageResponse.from(new PageImpl<>(List.of(), page, 0)), 0, 0);
        }

        // 부품 ID로 창고 재고를 결합하며, 재고 행이 없는 부품도 현재고 0, 미보유로 포함한다.
        Map<Long, Long> quantities = stockRepository.findAllByWarehouse_Id(warehouseId).stream()
                .collect(Collectors.toMap(Stock::getItemId, Stock::getCurrentQuantity));

        List<StockItemOptionResponse> options = items.stream()
                .map(item -> StockItemOptionResponse.of(item, quantities.get(item.id())))
                .toList();

        // 검색 일치 건수와 부족 건수는 부족 필터와 페이징 적용 전의 전체 후보를 기준으로 반환한다.
        // 부족 건수는 창고에 재고 행이 있는 부품만 센다.
        long shortageCount = options.stream().filter(StockItemOptionResponse::shortage).count();
        boolean shortageOnly = Boolean.TRUE.equals(request.shortageOnly());

        List<StockItemOptionResponse> sorted = options.stream()
                .filter(option -> !shortageOnly || option.shortage())
                .sorted(orderOf(ascending))
                .toList();

        // Item 부품 정보와 창고 재고를 결합한 전체 후보를 필터링하고 정렬한 뒤 메모리에서 페이지를 나눈다.
        int from = (int) Math.min(page.getOffset(), sorted.size());
        int to = from + Math.min(page.getPageSize(), sorted.size() - from);

        PageResponse<StockItemOptionResponse> result = PageResponse.from(new PageImpl<>(sorted.subList(from, to), page, sorted.size()));
        return new StockItemOptionPageResponse(result, options.size(), shortageCount);
    }

    private static Comparator<StockItemOptionResponse> orderOf(boolean ascending) {
        // 창고에 재고 행이 없던 부품은 정렬 방향과 관계없이 뒤로 보내고, 그 안에서는 같은 규칙으로 정렬한다.
        // 안전재고가 0인 부품은 각 묶음의 마지막에 두고, 비율이 같으면 부품 ID 오름차순으로 정렬한다.
        Comparator<StockItemOptionResponse> byRatio = StockItemOptionService::compareRatio;
        return Comparator.comparing((StockItemOptionResponse option) -> !option.stocked())
                .thenComparing(option -> option.safetyQuantity() == 0)
                .thenComparing(ascending ? byRatio : byRatio.reversed())
                .thenComparing(StockItemOptionResponse::itemId);
    }

    private static int compareRatio(StockItemOptionResponse left, StockItemOptionResponse right) {
        // 교차 곱으로 비교해 정수 범위 초과나 소수 반올림으로 순서가 바뀌지 않게 한다.
        BigInteger leftProduct = BigInteger.valueOf(left.currentQuantity()).multiply(BigInteger.valueOf(right.safetyQuantity()));
        BigInteger rightProduct = BigInteger.valueOf(right.currentQuantity()).multiply(BigInteger.valueOf(left.safetyQuantity()));
        return leftProduct.compareTo(rightProduct);
    }
}
