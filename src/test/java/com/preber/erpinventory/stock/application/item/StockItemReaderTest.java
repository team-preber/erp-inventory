package com.preber.erpinventory.stock.application.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.ItemClient;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemServiceResponse;
import feign.FeignException;
import feign.Request;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockItemReaderTest {

    @Mock
    private ItemClient itemClient;

    @InjectMocks
    private StockItemReader stockItemReader;

    private static ItemResponse item(long id) {
        return new ItemResponse(id, "SKU-" + id, "부품" + id, List.of("엔진"), null, "EA", 10, true);
    }

    private static ItemServiceResponse<List<ItemResponse>> found(List<Long> ids) {
        return new ItemServiceResponse<>(200, ids.stream().map(StockItemReaderTest::item).toList());
    }

    private static FeignException serverError() {
        Request request = Request.create(Request.HttpMethod.POST, "/internal/v1/items/batch", Map.of(), null,
                StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("getItems",
                Response.builder().status(500).request(request).headers(Map.of()).build());
    }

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
                .willReturn(new ItemServiceResponse<>(200, List.of()));

        Throwable thrown = catchThrowable(() -> stockItemReader.readItem(9L));

        assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.STOCK_ITEM_NOT_FOUND));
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
        given(itemClient.getItems(any())).willReturn(new ItemServiceResponse<>(200, null));

        Throwable thrown = catchThrowable(() -> stockItemReader.readItems(List.of(1L)));

        assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.ITEM_SERVICE_UNAVAILABLE));
    }
}
