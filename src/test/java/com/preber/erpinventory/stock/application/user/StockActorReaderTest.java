package com.preber.erpinventory.stock.application.user;

import static com.preber.erpinventory.support.CircuitBreakerFixture.callNotPermitted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.user.UserClient;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import feign.FeignException;
import feign.Request;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockActorReaderTest {

    private static final Long USER_ID = 3L;

    @Mock
    private UserClient userClient;

    @InjectMocks
    private StockActorReader stockActorReader;

    private static FeignException errorStatus(int status) {
        Request request = Request.create(Request.HttpMethod.GET, "/internal/v1/users/3", Map.of(), null,
                StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("getUser",
                Response.builder().status(status).reason("error").request(request).headers(Map.of()).build());
    }

    private static void assertUnavailable(Throwable thrown) {
        assertThat(thrown).isInstanceOfSatisfying(StockException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(StockErrorCode.USER_SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("사용자가 있으면 ID, 이름, 사번을 돌려준다")
    void returnsActor() {
        given(userClient.getUser(USER_ID)).willReturn(ErpResponse.ok(new UserResponse(USER_ID, "정민수", "BR002")));

        assertThat(stockActorReader.readActor(USER_ID)).isEqualTo(new UserResponse(USER_ID, "정민수", "BR002"));
    }

    @ParameterizedTest(name = "User {0}")
    @ValueSource(ints = {404, 500, 503, 401, 403})
    @DisplayName("User 호출이 404를 포함해 실패하면 처리자 없음으로 보지 않고 USER_SERVICE_UNAVAILABLE이다")
    void mapsFeignFailure(int status) {
        given(userClient.getUser(USER_ID)).willThrow(errorStatus(status));

        assertUnavailable(catchThrowable(() -> stockActorReader.readActor(USER_ID)));
    }

    @Test
    @DisplayName("서킷 브레이커가 차단해도 USER_SERVICE_UNAVAILABLE이다")
    void mapsOpenCircuit() {
        given(userClient.getUser(USER_ID)).willThrow(callNotPermitted());

        assertUnavailable(catchThrowable(() -> stockActorReader.readActor(USER_ID)));
    }

    @Test
    @DisplayName("응답 본문에 사용자가 없으면 USER_SERVICE_UNAVAILABLE이다")
    void rejectsEmptyBody() {
        given(userClient.getUser(USER_ID)).willReturn(ErpResponse.ok(null));

        assertUnavailable(catchThrowable(() -> stockActorReader.readActor(USER_ID)));
    }

    @Test
    @DisplayName("응답이 없으면 USER_SERVICE_UNAVAILABLE이다")
    void rejectsEmptyResponse() {
        given(userClient.getUser(USER_ID)).willReturn(null);

        assertUnavailable(catchThrowable(() -> stockActorReader.readActor(USER_ID)));
    }

    @ParameterizedTest(name = "응답 사용자 ID={0}")
    @NullSource
    @ValueSource(longs = 4L)
    @DisplayName("응답의 사용자 ID가 없거나 요청과 다르면 USER_SERVICE_UNAVAILABLE이다")
    void rejectsMismatchedActorId(Long id) {
        given(userClient.getUser(USER_ID)).willReturn(ErpResponse.ok(new UserResponse(id, "정민수", "BR002")));

        assertUnavailable(catchThrowable(() -> stockActorReader.readActor(USER_ID)));
    }
}
