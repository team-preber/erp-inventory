package com.preber.erpinventory.stock.application.service;

import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.branchWithId;
import static com.preber.erpinventory.warehouse.domain.fixture.WarehouseFixture.hqWithId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.global.security.Role;
import com.preber.erpinventory.stock.api.dto.request.StockItemOptionSearchRequest;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionPageResponse;
import com.preber.erpinventory.stock.api.dto.response.StockItemOptionResponse;
import com.preber.erpinventory.stock.application.item.StockItemReader;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionCondition;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionCountQueryDto;
import com.preber.erpinventory.stock.domain.repository.StockItemOptionQueryDto;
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
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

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
    @DisplayName("스냅샷 조회 결과의 순서대로 그 페이지의 부품만 Item에서 상세 정보를 받아 붙인다")
    void attachesItemDetailsToPageRows() {
        givenActiveWarehouse();
        StockItemOptionCondition condition = new StockItemOptionCondition(WAREHOUSE_ID, "필터", null, false);
        given(stockRepository.countItemOptions(condition)).willReturn(new StockItemOptionCountQueryDto(3, 1));
        given(stockRepository.searchItemOptions(condition, false, PageRequest.of(0, 2)))
                .willReturn(List.of(row(2L, true, 3, 10), row(1L, false, 0, 10)));
        given(stockItemReader.readItems(List.of(2L, 1L))).willReturn(Map.of(2L, item(2L), 1L, item(1L)));

        StockItemOptionPageResponse result = service.search(new StockItemOptionSearchRequest(
                WAREHOUSE_ID, " 필터 ", null, null, null, "stockRatio,desc", 0, 2), BRANCH);

        assertThat(result.page().getContent()).containsExactly(
                new StockItemOptionResponse(2L, "SKU-2", "필터", 12L, List.of("엔진", "필터"), "EA", true, 3, 10, true, 8400),
                new StockItemOptionResponse(1L, "SKU-1", "필터", 12L, List.of("엔진", "필터"), "EA", false, 0, 10, false, 8400));
        assertThat(result.page().getTotalElements()).isEqualTo(3);
        assertThat(result.page().isHasNext()).isTrue();
        assertThat(result.matchedCount()).isEqualTo(3);
        assertThat(result.shortageCount()).isEqualTo(1);
        verify(stockItemReader, never()).readCategoriesWithChildren(any());
    }

    @Test
    @DisplayName("부족만 보면 전체 건수는 부족 건수이고 검색 일치 건수는 부족 필터 전 값을 유지한다")
    void usesShortageCountAsTotalWhenShortageOnly() {
        givenActiveWarehouse();
        StockItemOptionCondition condition = new StockItemOptionCondition(WAREHOUSE_ID, null, null, true);
        given(stockRepository.countItemOptions(condition)).willReturn(new StockItemOptionCountQueryDto(5, 1));
        given(stockRepository.searchItemOptions(condition, true, PageRequest.of(0, 10)))
                .willReturn(List.of(row(4L, true, 1, 10)));
        given(stockItemReader.readItems(List.of(4L))).willReturn(Map.of(4L, item(4L)));

        StockItemOptionPageResponse result = service.search(new StockItemOptionSearchRequest(
                WAREHOUSE_ID, null, null, null, true, null, null, null), BRANCH);

        assertThat(result.page().getTotalElements()).isEqualTo(1);
        assertThat(result.matchedCount()).isEqualTo(5);
        assertThat(result.shortageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("조건에 맞는 부품이 없으면 페이지를 조회하지 않고 Item도 부르지 않는다")
    void returnsEmptyPageWithoutItemLookup() {
        givenActiveWarehouse();
        StockItemOptionCondition condition = new StockItemOptionCondition(WAREHOUSE_ID, "없음", null, false);
        given(stockRepository.countItemOptions(condition)).willReturn(new StockItemOptionCountQueryDto(0, 0));

        StockItemOptionPageResponse result = service.search(new StockItemOptionSearchRequest(
                WAREHOUSE_ID, "없음", null, null, null, null, null, null), BRANCH);

        assertThat(result.page().getContent()).isEmpty();
        assertThat(result.page().getTotalElements()).isZero();
        assertThat(result.matchedCount()).isZero();
        verify(stockRepository, never()).searchItemOptions(any(), anyBoolean(), any());
        verifyNoInteractions(stockItemReader);
    }

    @Nested
    @DisplayName("분류 조건")
    class CategoryFilter {

        @Test
        @DisplayName("분류 조건이 없으면 Item에 분류를 묻지 않는다")
        void skipsCategoryLookupWithoutCategory() {
            givenActiveWarehouse();
            given(stockRepository.countItemOptions(any())).willReturn(new StockItemOptionCountQueryDto(0, 0));

            service.search(request(null), BRANCH);

            verifyNoInteractions(stockItemReader);
        }

        @Test
        @DisplayName("대분류만 오면 대분류와 그 아래 분류 ID로 거른다")
        void filtersByRootCategoryAndChildren() {
            givenActiveWarehouse();
            given(stockItemReader.readCategoriesWithChildren(List.of(1L))).willReturn(Map.of(
                    1L, category(1L, null), 13L, category(13L, 1L), 12L, category(12L, 1L)));
            given(stockRepository.countItemOptions(any())).willReturn(new StockItemOptionCountQueryDto(0, 0));

            service.search(categoryRequest(1L, null), BRANCH);

            verify(stockRepository).countItemOptions(
                    new StockItemOptionCondition(WAREHOUSE_ID, null, List.of(1L, 12L, 13L), false));
        }

        @Test
        @DisplayName("대분류와 그 아래 분류가 함께 오면 그 분류로만 거르고, 함께 받은 대분류의 다른 하위 분류는 넣지 않는다")
        void filtersByCategoryUnderRoot() {
            givenActiveWarehouse();
            given(stockItemReader.readCategoriesWithChildren(List.of(1L, 12L))).willReturn(Map.of(
                    1L, category(1L, null), 12L, category(12L, 1L), 13L, category(13L, 1L)));
            given(stockRepository.countItemOptions(any())).willReturn(new StockItemOptionCountQueryDto(0, 0));

            service.search(categoryRequest(1L, 12L), BRANCH);

            verify(stockRepository).countItemOptions(new StockItemOptionCondition(WAREHOUSE_ID, null, List.of(12L), false));
        }

        @Test
        @DisplayName("분류만 오고 그 분류가 대분류면 Item 검색처럼 그 아래 분류도 함께 거른다")
        void filtersByTopLevelCategoryAlone() {
            givenActiveWarehouse();
            given(stockItemReader.readCategoriesWithChildren(List.of(1L)))
                    .willReturn(Map.of(1L, category(1L, null), 12L, category(12L, 1L)));
            given(stockRepository.countItemOptions(any())).willReturn(new StockItemOptionCountQueryDto(0, 0));

            service.search(categoryRequest(null, 1L), BRANCH);

            verify(stockRepository).countItemOptions(new StockItemOptionCondition(WAREHOUSE_ID, null, List.of(1L, 12L), false));
        }

        static Stream<Arguments> invalidCases() {
            return Stream.of(
                    Arguments.of(1L, null, Map.of(), StockErrorCode.CATEGORY_NOT_FOUND),
                    Arguments.of(12L, null, Map.of(12L, category(12L, 1L)), StockErrorCode.ITEM_SEARCH_ROOT_NOT_TOP_LEVEL),
                    Arguments.of(null, 12L, Map.of(), StockErrorCode.CATEGORY_NOT_FOUND),
                    Arguments.of(2L, 12L, Map.of(2L, category(2L, null), 12L, category(12L, 1L)),
                            StockErrorCode.ITEM_SEARCH_CATEGORY_MISMATCH));
        }

        @ParameterizedTest(name = "{3}")
        @MethodSource("invalidCases")
        @DisplayName("없는 분류, 대분류 자리의 중분류, 대분류에 속하지 않는 분류는 Item 검색과 같은 오류로 거부하고 조회하지 않는다")
        void rejectsInvalidCategories(Long rootCategoryId, Long categoryId, Map<Long, CategoryResponse> found,
                                      StockErrorCode expected) {
            givenActiveWarehouse();
            given(stockItemReader.readCategoriesWithChildren(any())).willReturn(found);

            assertThatThrownBy(() -> service.search(categoryRequest(rootCategoryId, categoryId), BRANCH))
                    .isInstanceOfSatisfying(StockException.class,
                            error -> assertThat(error.getErrorCode()).isEqualTo(expected));
            verifyNoInteractions(stockRepository);
        }

        private StockItemOptionSearchRequest categoryRequest(Long rootCategoryId, Long categoryId) {
            return new StockItemOptionSearchRequest(WAREHOUSE_ID, null, rootCategoryId, categoryId, null, null, null, null);
        }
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

    private static StockItemOptionSearchRequest request(String sort) {
        return new StockItemOptionSearchRequest(WAREHOUSE_ID, null, null, null, null, sort, 0, null);
    }

    private void givenActiveWarehouse() {
        given(warehouseRepository.findById(WAREHOUSE_ID)).willReturn(Optional.of(warehouse));
    }

    private static StockItemOptionQueryDto row(long itemId, boolean stocked, long quantity, long safetyQuantity) {
        return new StockItemOptionQueryDto(itemId, 12L, stocked, quantity, safetyQuantity);
    }

    private static ItemResponse item(long id) {
        return new ItemResponse(id, "SKU-" + id, "필터", List.of("엔진", "필터"), null, "EA", 10, 8400L, true);
    }

    private static CategoryResponse category(long id, Long parentCategoryId) {
        return new CategoryResponse(id, parentCategoryId);
    }
}
