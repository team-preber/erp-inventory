package com.preber.erpinventory.stock.application.user;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import com.preber.erpinventory.stock.infra.client.user.UserClient;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * User 서비스의 사용자 단건 조회로 재고 이력 처리자를 읽는다. 재고 DB는 처리자 ID만 저장한다.
 * 사용자는 삭제되지 않으므로 404를 포함한 모든 실패를 처리자 없음으로 보지 않고 503으로 막는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockActorReader {

    private final UserClient userClient;

    public UserResponse readActor(Long userId) {
        ErpResponse<UserResponse> response;
        try {
            response = userClient.getUser(userId);
        } catch (FeignException exception) {
            log.warn("처리자 조회에 실패했습니다. userId={}, status={}", userId, exception.status(), exception);
            throw new StockException(StockErrorCode.USER_SERVICE_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("처리자 조회가 차단됐습니다. userId={}, reason={}", userId, exception.getMessage());
            throw new StockException(StockErrorCode.USER_SERVICE_UNAVAILABLE);
        }
        UserResponse actor = response == null ? null : response.getData();
        if (actor == null || !userId.equals(actor.id())) {
            log.warn("처리자 조회 응답의 사용자 정보가 올바르지 않습니다. userId={}", userId);
            throw new StockException(StockErrorCode.USER_SERVICE_UNAVAILABLE);
        }
        return actor;
    }
}
