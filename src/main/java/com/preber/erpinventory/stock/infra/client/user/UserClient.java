package com.preber.erpinventory.stock.infra.client.user;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.stock.infra.client.user.dto.response.UserResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "erp-user", url = "${erp.clients.user.url}",
        path = "/internal/v1/users", fallbackFactory = UserClientFallbackFactory.class)
public interface UserClient {

    // 사용자 단건 조회. 계정 상태와 관계없이 반환한다.
    @GetMapping("/{userId}")
    ErpResponse<UserResponse> getUser(@PathVariable("userId") Long userId);
}
