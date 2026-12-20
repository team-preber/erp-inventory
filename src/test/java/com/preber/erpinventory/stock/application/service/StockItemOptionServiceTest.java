package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.stock.domain.fixture.StockFixture.stock;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockItemOptionSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionPageResponse;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.repository.StockRepository;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemInternalSearchResponse;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockItemOptionServiceTest {

    private static final long WAREHOUSE_ID = 9L;
    private static final AuthenticatedUser BRANCH = new AuthenticatedUser(1L, Role.BRANCH_STAFF, WAREHOUSE_ID);

    @Mock private WarehouseRepository warehouseRepository;
    @Mock private StockRepository stockRepository;
    @Mock private StockItemReader stockItemReader;
    private final Warehouse warehouse = branchWithId(WAREHOUSE_ID, "BR-01", "강남지점", hqWithId(1L, "HQ-01", "서울 창고"));
    @InjectMocks private StockItemOptionService service;

    @Test
    @DisplayName("부족은 재고 행이 있는 부품만 세고 검색 일치 건수는 부족 필터 적용 전 기준으로 유지한다")
    void returnsMissingStockAndPriceForBranch() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems("필터", 10L, 12L))
                .willReturn(List.of(item(2L, 10), item(3L, 0), item(1L, 10)));
        given(stockRepository.findAllByWarehouse_Id(WAREHOUSE_ID)).willReturn(List.of(stockOf(2L, 3L)));

        StockItemOptionPageResponse result = service.search(new StockItemOptionSearchRequest(
                WAREHOUSE_ID, " 필터 ", 10L, 12L, true, null, 0, 1), BRANCH);

        assertThat(result.page().getContent()).containsExactly(
                new StockItemOptionResponse(2L, "SKU-2", "필터", 12L, List.of("엔진", "필터"), "EA", true, 3, 10, true, 8400));
        assertThat(result.matchedCount()).isEqualTo(3);
        assertThat(result.shortageCount()).isEqualTo(1);
        assertThat(result.page().getTotalElements()).isEqualTo(1);
        assertThat(result.page().isHasNext()).isFalse();
    }

    @Test
    @DisplayName("비율 내림차순에서도 안전재고 0은 마지막이고 비율이 같으면 ID가 작은 부품부터 반환한다")
    void sortsRatiosBeforePagination() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems(null, null, null))
                .willReturn(List.of(item(4L, 0), item(3L, 10), item(2L, 20), item(1L, 10)));
        given(stockRepository.findAllByWarehouse_Id(WAREHOUSE_ID))
                .willReturn(List.of(stockOf(1L, 15), stockOf(2L, 10), stockOf(3L, 5)));

        StockItemOptionPageResponse result = service.search(request("stockRatio,desc"), BRANCH);

        assertThat(result.page().getContent()).extracting(StockItemOptionResponse::itemId).containsExactly(1L, 2L, 3L, 4L);
        assertThat(result.page().getSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("재고 행이 없는 부품은 비율과 정렬 방향에 관계없이 재고 행이 있는 부품 뒤에 둔다")
    void placesItemsWithoutStockRowLast() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems(null, null, null))
                .willReturn(List.of(item(1L, 10), item(2L, 0), item(3L, 10), item(4L, 10), item(5L, 0)));
        given(stockRepository.findAllByWarehouse_Id(WAREHOUSE_ID))
                .willReturn(List.of(stockOf(3L, 20), stockOf(4L, 0), stockOf(5L, 7)));

        StockItemOptionPageResponse asc = service.search(request(null), BRANCH);
        StockItemOptionPageResponse desc = service.search(request("stockRatio,desc"), BRANCH);

        assertThat(asc.page().getContent()).extracting(StockItemOptionResponse::itemId).containsExactly(4L, 3L, 5L, 1L, 2L);
        assertThat(desc.page().getContent()).extracting(StockItemOptionResponse::itemId).containsExactly(3L, 4L, 5L, 1L, 2L);
        assertThat(asc.page().getContent().get(3)).satisfies(missing -> {
            assertThat(missing.itemId()).isEqualTo(1L);
            assertThat(missing.stocked()).isFalse();
            assertThat(missing.currentQuantity()).isZero();
            assertThat(missing.shortage()).isFalse();
        });
        assertThat(asc.page().getContent().get(0)).satisfies(empty -> {
            assertThat(empty.itemId()).isEqualTo(4L);
            assertThat(empty.stocked()).isTrue();
            assertThat(empty.shortage()).isTrue();
        });
        assertThat(asc.shortageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("재고 행이 있고 현재고가 0이면 안전재고가 0이어도 부족으로 센다")
    void countsEmptyStockRowAsShortageEvenWithoutSafetyQuantity() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems(null, null, null))
                .willReturn(List.of(item(1L, 0), item(2L, 0)));
        given(stockRepository.findAllByWarehouse_Id(WAREHOUSE_ID))
                .willReturn(List.of(stockOf(1L, 0), stockOf(2L, 5)));

        StockItemOptionPageResponse result = service.search(request(null), BRANCH);

        assertThat(result.page().getContent())
                .filteredOn(StockItemOptionResponse::shortage)
                .extracting(StockItemOptionResponse::itemId)
                .containsExactly(1L);
        assertThat(result.shortageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("지점 소속 밖 창고는 조회 전에 403으로 거부한다")
    void rejectsOtherWarehouseBeforeLookup() {
        StockItemOptionSearchRequest request = new StockItemOptionSearchRequest(
                1L, null, null, null, null, null, null, null);

        assertThatThrownBy(() -> service.search(request, BRANCH))
                .isInstanceOfSatisfying(WarehouseException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(WarehouseErrorCode.WAREHOUSE_ACCESS_DENIED));
        verifyNoInteractions(warehouseRepository, stockRepository, stockItemReader);
    }

    @Test
    @DisplayName("창고가 없으면 404 WAREHOUSE_NOT_FOUND이고 부품과 재고를 조회하지 않는다")
    void rejectsMissingWarehouse() {
        given(warehouseRepository.findById(WAREHOUSE_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.search(request(null), BRANCH))
                .isInstanceOfSatisfying(WarehouseException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        verifyNoInteractions(stockItemReader, stockRepository);
    }

    @Test
    @DisplayName("비활성 창고는 404 WAREHOUSE_NOT_FOUND이고 부품과 재고를 조회하지 않는다")
    void rejectsInactiveWarehouse() {
        warehouse.changeActive(false);
        given(warehouseRepository.findById(WAREHOUSE_ID)).willReturn(Optional.of(warehouse));

        assertThatThrownBy(() -> service.search(request(null), BRANCH))
                .isInstanceOfSatisfying(WarehouseException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));
        verifyNoInteractions(stockItemReader, stockRepository);
    }

    @Test
    @DisplayName("검색된 부품이 없으면 재고를 조회하지 않고 빈 페이지와 건수 0을 반환한다")
    void returnsEmptyPageWithoutStockLookup() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems("없음", null, null)).willReturn(List.of());

        StockItemOptionPageResponse result = service.search(new StockItemOptionSearchRequest(
                WAREHOUSE_ID, "없음", null, null, null, null, null, null), BRANCH);

        assertThat(result.page().getContent()).isEmpty();
        assertThat(result.page().getTotalElements()).isZero();
        assertThat(result.matchedCount()).isZero();
        assertThat(result.shortageCount()).isZero();
        verifyNoInteractions(stockRepository);
    }

    @Test
    @DisplayName("Item 검색이 실패하면 그 오류를 그대로 전달하고 재고를 조회하지 않는다")
    void propagatesItemCatalogFailure() {
        givenActiveWarehouse();
        given(stockItemReader.searchActiveItems(null, null, null))
                .willThrow(new StockException(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> service.search(request(null), BRANCH))
                .isInstanceOfSatisfying(StockException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
        verify(stockItemReader).searchActiveItems(null, null, null);
        verifyNoInteractions(stockRepository);
    }

    private static StockItemOptionSearchRequest request(String sort) {
        return new StockItemOptionSearchRequest(WAREHOUSE_ID, null, null, null, null, sort, 0, null);
    }

    private void givenActiveWarehouse() {
        given(warehouseRepository.findById(WAREHOUSE_ID)).willReturn(Optional.of(warehouse));
    }

    private static ItemInternalSearchResponse item(long id, long safetyQuantity) {
        return new ItemInternalSearchResponse(id, "SKU-" + id, "필터", 12L, List.of("엔진", "필터"), "EA", safetyQuantity, 8400);
    }

    private Stock stockOf(long itemId, long quantity) {
        return stock(warehouse, itemId, "SKU-" + itemId, quantity);
    }
}
