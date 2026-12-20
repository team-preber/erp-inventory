package com.preber.erpinventory.stock.application.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.item.ItemClient;
import com.preber.erpinventory.stock.infra.client.item.dto.request.ItemBatchRequest;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemInternalSearchResponse;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class StockItemReaderTest {

    private static final Request SEARCH_REQUEST = Request.create(
            Request.HttpMethod.GET, "/internal/v1/items", Map.of(), null, StandardCharsets.UTF_8, null);

    @Mock
    private ItemClient itemClient;

    private StockItemReader stockItemReader;

    @BeforeEach
    void setUp() {
        stockItemReader = new StockItemReader(itemClient, JsonMapper.builder().build());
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

    private void givenItemError(int status, String body) {
        Response.Builder response = Response.builder()
                .status(status).reason("error").request(SEARCH_REQUEST).headers(Map.of());
        if (body != null) {
            response.body(body, StandardCharsets.UTF_8);
        }
        given(itemClient.searchItems("필터", 1L, 11L))
                .willThrow(FeignException.errorStatus("ItemClient#searchItems", response.build()));
    }

    private static void assertErrorCode(Throwable thrown, StockErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(StockException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    static Stream<Arguments> knownItemErrors() {
        return Stream.of(
                Arguments.of(404, "CATEGORY_NOT_FOUND", StockErrorCode.CATEGORY_NOT_FOUND),
                Arguments.of(400, "ITEM_SEARCH_ROOT_NOT_TOP_LEVEL", StockErrorCode.ITEM_SEARCH_ROOT_NOT_TOP_LEVEL),
                Arguments.of(400, "ITEM_SEARCH_CATEGORY_MISMATCH", StockErrorCode.ITEM_SEARCH_CATEGORY_MISMATCH));
    }

    static Stream<Arguments> unavailableItemErrors() {
        return Stream.of(
                Arguments.of("상태와 코드가 맞지 않는 오류", 400, "{\"code\":\"CATEGORY_NOT_FOUND\"}"),
                Arguments.of("알 수 없는 코드", 400, "{\"code\":\"INVALID_INPUT_VALUE\"}"),
                Arguments.of("JSON이 아닌 본문", 404, "not-json"),
                Arguments.of("본문 없는 404", 404, null),
                Arguments.of("서버 오류", 500, "{\"code\":\"CATEGORY_NOT_FOUND\"}"),
                Arguments.of("인증 실패", 401, "{\"code\":\"UNAUTHORIZED\"}"));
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
    @DisplayName("부품 내부 검색")
    class SearchActiveItems {

        @Test
        @DisplayName("검색 조건을 그대로 Item에 넘기고 받은 부품 목록을 반환한다")
        void returnsSearchedItems() {
            ItemInternalSearchResponse item = new ItemInternalSearchResponse(
                    214L, "ENG-OIL", "엔진오일", 11L, List.of("엔진", "오일"), "EA", 50, 8400);
            given(itemClient.searchItems("필터", 1L, 11L)).willReturn(ErpResponse.ok(List.of(item)));

            List<ItemInternalSearchResponse> result = stockItemReader.searchActiveItems("필터", 1L, 11L);

            assertThat(result).containsExactly(item);
        }

        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("com.preber.erpinventory.stock.application.item.StockItemReaderTest#knownItemErrors")
        @DisplayName("Item의 분류 검색 오류는 상태와 코드가 함께 맞을 때 같은 재고 오류 코드로 바꾼다")
        void mapsKnownItemErrors(int status, String code, StockErrorCode expected) {
            givenItemError(status, "{\"status\":" + status + ",\"code\":\"" + code + "\"}");

            Throwable thrown = catchThrowable(() -> stockItemReader.searchActiveItems("필터", 1L, 11L));

            assertErrorCode(thrown, expected);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("com.preber.erpinventory.stock.application.item.StockItemReaderTest#unavailableItemErrors")
        @DisplayName("변환할 수 없는 Item 오류는 503 ITEM_SERVICE_UNAVAILABLE로 바꾼다")
        void mapsOtherErrorsToUnavailable(String description, int status, String body) {
            givenItemError(status, body);

            Throwable thrown = catchThrowable(() -> stockItemReader.searchActiveItems("필터", 1L, 11L));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }

        @Test
        @DisplayName("Item 응답에 data가 없으면 503 ITEM_SERVICE_UNAVAILABLE이다")
        void rejectsResponseWithoutData() {
            given(itemClient.searchItems("필터", 1L, 11L)).willReturn(ErpResponse.ok(null));

            Throwable thrown = catchThrowable(() -> stockItemReader.searchActiveItems("필터", 1L, 11L));

            assertErrorCode(thrown, StockErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
    }
}
