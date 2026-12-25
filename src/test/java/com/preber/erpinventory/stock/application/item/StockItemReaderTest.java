package com.preber.erpinventory.stock.application.item;

import static com.preber.erpinventory.support.CircuitBreakerFixture.callNotPermitted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.ItemCategoryClient;
import com.preber.erpinventory.stock.infra.client.item.ItemClient;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.CategoryResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import feign.FeignException;
import feign.Request;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockItemReaderTest {

    @Mock
    private ItemClient itemClient;

    @Mock
    private ItemCategoryClient itemCategoryClient;

    private StockItemReader stockItemReader;

    @BeforeEach
    void setUp() {
        stockItemReader = new StockItemReader(itemClient, itemCategoryClient);
    }

    private static ItemResponse item(long id) {
        return new ItemResponse(id, "SKU-" + id, "부품" + id, List.of("엔진"), null, "EA", 10, null, true);
    }

    private static ErpResponse<List<ItemResponse>> found(List<Long> ids) {
        return ErpResponse.ok(ids.stream().map(StockItemReaderTest::item).toList());
    }

    private static FeignException serverError() {
        Request request = Request.create(Request.HttpMethod.POST, "/internal/v1/items/batch", Map.of(), null,
                StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("getItems",
                Response.builder().status(500).request(request).headers(Map.of()).build());
    }

    private static void assertErrorCode(Throwable thrown, StockErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Nested
    @DisplayName("부품 일괄 조회")
    class ReadItems {

        @Test
        @DisplayName("중복을 없앤 ID를 1000개씩 나눠 요청하고 찾은 부품을 ID로 모은다")
        void requestsInBatchesOf1000() {
            List<Long> ids = LongStream.rangeClosed(1, 1500).boxed().toList();
            given(itemClient.getItems(any())).willAnswer(invocation ->
                    found(invocation.<ItemBatchRequest>getArgument(0).itemIds()));

            Map<Long, ItemResponse> items = stockItemReader.readItems(
                    Stream.concat(ids.stream(), ids.stream()).toList());

            ArgumentCaptor<ItemBatchRequest> requests = ArgumentCaptor.forClass(ItemBatchRequest.class);
            verify(itemClient, times(2)).getItems(requests.capture());
            assertThat(requests.getAllValues()).extracting(request -> request.itemIds().size()).containsExactly(1000, 500);
            assertThat(items).hasSize(1500);
        }

        @Test
        @DisplayName("ID가 없으면 Item을 호출하지 않는다")
        void skipsEmptyIds() {
            assertThat(stockItemReader.readItems(List.of())).isEmpty();
            verify(itemClient, never()).getItems(any());
        }

        @Test
        @DisplayName("단건 조회에서 응답에 부품이 없으면 STOCK_ITEM_NOT_FOUND다")
        void rejectsMissingItem() {
            given(itemClient.getItems(new ItemBatchRequest(List.of(9L))))
                    .willReturn(ErpResponse.ok(List.of()));

            Throwable thrown = catchThrowable(() -> stockItemReader.readItem(9L));

            assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                    exception -> assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_ITEM_NOT_FOUND));
        }

        @Test
        @DisplayName("서킷 브레이커가 차단해도 ITEM_SERVICE_UNAVAILABLE이다")
        void mapsOpenCircuit() {
            given(itemClient.getItems(any())).willThrow(callNotPermitted());

            Throwable thrown = catchThrowable(() -> stockItemReader.readItems(List.of(1L)));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }

        @Test
        @DisplayName("Item 호출이 실패하면 ITEM_SERVICE_UNAVAILABLE이다")
        void mapsFeignFailure() {
            given(itemClient.getItems(any())).willThrow(serverError());

            Throwable thrown = catchThrowable(() -> stockItemReader.readItems(List.of(1L)));

            assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                    assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
        }

        @Test
        @DisplayName("응답 본문에 부품 목록이 없으면 부품이 없다고 가정하지 않고 ITEM_SERVICE_UNAVAILABLE이다")
        void rejectsEmptyBody() {
            given(itemClient.getItems(any())).willReturn(ErpResponse.ok(null));

            Throwable thrown = catchThrowable(() -> stockItemReader.readItems(List.of(1L)));

            assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                    assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
        }
    }

    @Nested
    @DisplayName("분류 일괄 조회")
    class ReadCategories {

        @Test
        @DisplayName("하위 분류 포함으로 조회해 찾은 분류를 ID로 모으고 없는 ID는 결과에 넣지 않는다")
        void collectsFoundCategories() {
            given(itemCategoryClient.getCategories(List.of(1L, 12L), true))
                    .willReturn(ErpResponse.ok(List.of(new CategoryResponse(12L, 1L))));

            Map<Long, CategoryResponse> result = stockItemReader.readCategoriesWithChildren(List.of(1L, 12L));

            assertThat(result).containsExactly(entry(12L, new CategoryResponse(12L, 1L)));
        }

        @Test
        @DisplayName("서킷 브레이커가 차단해도 ITEM_SERVICE_UNAVAILABLE이다")
        void mapsOpenCircuit() {
            given(itemCategoryClient.getCategories(List.of(1L), true)).willThrow(callNotPermitted());

            Throwable thrown = catchThrowable(() -> stockItemReader.readCategoriesWithChildren(List.of(1L)));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }

        @Test
        @DisplayName("Item 호출이 실패하면 ITEM_SERVICE_UNAVAILABLE이다")
        void mapsFailureToUnavailable() {
            given(itemCategoryClient.getCategories(List.of(1L), true)).willThrow(serverError());

            Throwable thrown = catchThrowable(() -> stockItemReader.readCategoriesWithChildren(List.of(1L)));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }

        @Test
        @DisplayName("응답에 분류 목록이 없으면 분류가 없다고 가정하지 않고 ITEM_SERVICE_UNAVAILABLE이다")
        void rejectsResponseWithoutData() {
            given(itemCategoryClient.getCategories(List.of(1L), true)).willReturn(ErpResponse.ok(null));

            Throwable thrown = catchThrowable(() -> stockItemReader.readCategoriesWithChildren(List.of(1L)));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
    }
}
