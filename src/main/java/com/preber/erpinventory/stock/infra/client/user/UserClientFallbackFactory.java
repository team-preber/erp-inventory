package com.preber.erpinventory.stock.infra.client.user;

import com.preber.erpinventory.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

/** UserClient 호출이 실패하거나 차단됐을 때 원래 예외를 그대로 넘긴다. */
@Component
public class UserClientFallbackFactory extends RethrowingFallbackFactory<UserClient> {

    public UserClientFallbackFactory() {
        super(UserClient.class);
    }
}
