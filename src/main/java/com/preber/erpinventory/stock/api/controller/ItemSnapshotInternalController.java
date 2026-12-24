package com.preber.erpinventory.stock.api.controller;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.global.security.HqRoles;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotBatchRequest;
import com.preber.erpinventory.stock.application.item.ItemSnapshotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Item이 요청 사용자의 토큰으로 호출하는 스냅샷 동기화 API. Gateway로 외부에 열지 않는다. */
@Tag(name = "부품 스냅샷 (내부)", description = "Item 서비스와의 부품 동기화 API")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 토큰 없음, 만료, 위조")
@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: 허용 권한에 없는 역할")
@RestController
@RequestMapping("/internal/v1/item-snapshots")
@RequiredArgsConstructor
public class ItemSnapshotInternalController {

    private final ItemSnapshotService itemSnapshotService;

    @Operation(summary = "부품 스냅샷 일괄 동기화", description = """
            - 호출 서비스: Item
            - 인증: 호출 서비스가 전달한 사용자 액세스 토큰
            - 허용 권한: ADMIN, HQ_MANAGER, HQ_STAFF
            - 기존 스냅샷과 같거나 높은 부품 버전을 반영하고 한 배치를 한 트랜잭션으로 처리한다 (같은 버전 재전송은 덮어쓴다)
            - 낮은 부품 버전도 성공으로 처리하며 응답은 요청받은 부품 수다
            """)
    @ApiResponse(responseCode = "200", description = "배치 동기화 성공, 처리한 요청 건수 반환")
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT_VALUE: 필수 필드 누락, 범위를 벗어난 데이터 또는 배치 크기")
    @HqRoles
    @PostMapping("/batch")
    public ErpResponse<Long> syncBatch(@RequestBody @Valid ItemSnapshotBatchRequest request) {
        return ErpResponse.ok(itemSnapshotService.syncBatch(request));
    }
}
