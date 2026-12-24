package com.preber.erpinventory.warehouse.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.preber.erpcommon.redis.autoconfigure.ErpLockWebAutoConfiguration;
import com.preber.erpcommon.redis.lock.LockTimeoutException;
import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseCreateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseSearchRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.request.WarehouseUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseResponse;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseSummaryResponse;
import com.preber.erpinventory.warehouse.application.service.WarehouseService;
import com.preber.erpinventory.warehouse.application.service.WarehouseStatusChangeService;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 창고 API의 요청 바인딩, 입력 검증, 응답 형식과 오류 변환을 검증한다.
 * 역할별 접근은 WarehouseControllerAuthorizationTest가 맡고, 여기서는 모든 API를 허용하는 ADMIN 토큰으로 요청한다.
 */
@WebMvcTest(WarehouseController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpLockWebAutoConfiguration.class,
        ErpSecurityAutoConfiguration.class})
class WarehouseControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String ADMIN_TOKEN = TOKENS.validToken("ADMIN");

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private WarehouseService warehouseService;

    @MockitoBean
    private WarehouseStatusChangeService warehouseStatusChangeService;

    private static WarehouseSummaryResponse branchSummary(boolean active) {
        return new WarehouseSummaryResponse(102L, "WH-BR-001", "서울 강남지점 창고", WarehouseType.BRANCH,
                1L, "서울 창고", "서울특별시 강남구", active);
    }

    private static MockMvcRequestBuilder authorized(MockMvcRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + ADMIN_TOKEN);
    }

    private MvcTestResult get(String uri) {
        return authorized(mvc.get().uri(uri)).exchange();
    }

    private MvcTestResult postJson(String uri, String body) {
        return authorized(mvc.post().uri(uri)).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult putJson(String uri, String body) {
        return authorized(mvc.put().uri(uri)).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult patchJson(String uri, String body) {
        return authorized(mvc.patch().uri(uri)).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private static void assertError(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status.value());
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().doesNotHavePath("$.data");
    }

    private static void assertInvalidFields(MvcTestResult result, List<String> fields) {
        assertError(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray()
                .containsExactlyInAnyOrderElementsOf(fields);
    }

    @Nested
    @DisplayName("창고 목록 조회")
    class GetWarehouses {

        @Test
        @DisplayName("검색 조건을 요청 객체로 바인딩하고 페이지 응답을 200으로 반환한다")
        void bindsConditionsAndReturnsPage() {
            given(warehouseService.getWarehouses(any())).willReturn(PageResponse.from(
                    new PageImpl<>(List.of(branchSummary(true)), PageRequest.of(0, 20), 1)));

            MvcTestResult result = authorized(mvc.get().uri("/api/v1/warehouses")
                    .param("keyword", "서울")
                    .param("type", "BRANCH")
                    .param("active", "true")
                    .param("supplyWarehouseId", "1")
                    .param("page", "0")
                    .param("size", "20")
                    .param("sort", "name,asc"))
                    .exchange();

            verify(warehouseService).getWarehouses(
                    new WarehouseSearchRequest("서울", WarehouseType.BRANCH, true, 1L, 0, 20, "name,asc"));
            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content[0].code").isEqualTo("WH-BR-001");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].supplyWarehouseName").isEqualTo("서울 창고");
            assertThat(result).bodyJson().extractingPath("$.data.totalElements").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.hasNext").isEqualTo(false);
        }

        @Test
        @DisplayName("잘못된 페이지 값과 담당 공급 창고 ID는 400 INVALID_INPUT_VALUE이고 서비스를 호출하지 않는다")
        void rejectsInvalidPaging() {
            MvcTestResult result = authorized(mvc.get().uri("/api/v1/warehouses")
                    .param("page", "-1")
                    .param("size", "51")
                    .param("supplyWarehouseId", "0"))
                    .exchange();

            assertInvalidFields(result, List.of("page", "size", "supplyWarehouseId"));
            verify(warehouseService, never()).getWarehouses(any());
        }

        @Test
        @DisplayName("없는 창고 유형은 400 INVALID_INPUT_VALUE")
        void rejectsUnknownType() {
            MvcTestResult result = authorized(mvc.get().uri("/api/v1/warehouses").param("type", "CENTER")).exchange();

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
            verify(warehouseService, never()).getWarehouses(any());
        }
    }

    @Nested
    @DisplayName("창고 상세 조회")
    class GetWarehouse {

        @Test
        @DisplayName("HQ 상세는 담당 공급 창고 필드를 null로, 지점 수를 함께 반환한다")
        void returnsHqDetailWithBranchCount() {
            given(warehouseService.getWarehouse(1L)).willReturn(new WarehouseResponse(1L, "WH-HQ-001",
                    "서울 창고", WarehouseType.HQ, null, null, null, "서울특별시 영등포구", true, 37L));

            MvcTestResult result = get("/api/v1/warehouses/1");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.branchCount").isEqualTo(37);
            assertThat(result).bodyJson().hasPathSatisfying("$.data.supplyWarehouseId",
                    value -> assertThat(value).isNull());
            assertThat(result).bodyJson().hasPathSatisfying("$.data.supplyWarehouseCode",
                    value -> assertThat(value).isNull());
        }

        @Test
        @DisplayName("BRANCH 상세에는 branchCount 필드가 없다")
        void omitsBranchCountForBranch() {
            given(warehouseService.getWarehouse(102L)).willReturn(new WarehouseResponse(102L, "WH-BR-001",
                    "서울 강남지점 창고", WarehouseType.BRANCH, 1L, "WH-HQ-001", "서울 창고", null, true, null));

            MvcTestResult result = get("/api/v1/warehouses/102");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.supplyWarehouseCode").isEqualTo("WH-HQ-001");
            assertThat(result).bodyJson().doesNotHavePath("$.data.branchCount");
        }

        @Test
        @DisplayName("창고가 없으면 404 WAREHOUSE_NOT_FOUND이고 errors가 없다")
        void returnsNotFound() {
            given(warehouseService.getWarehouse(99L))
                    .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

            MvcTestResult result = get("/api/v1/warehouses/99");

            assertError(result, HttpStatus.NOT_FOUND, "WAREHOUSE_NOT_FOUND");
            assertThat(result).bodyJson().doesNotHavePath("$.errors");
        }

        @Test
        @DisplayName("창고 ID가 숫자가 아니면 400 INVALID_INPUT_VALUE")
        void rejectsNonNumericId() {
            MvcTestResult result = get("/api/v1/warehouses/abc");

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        }
    }

    @Nested
    @DisplayName("내 소속 창고 조회")
    class GetMyWarehouse {

        @Test
        @DisplayName("본사 역할은 지점 사용자가 아닌 것으로 서비스에 넘기고 data 없이 200을 반환한다")
        void passesHqUser() {
            given(warehouseService.getMyWarehouse(false, null)).willReturn(null);

            MvcTestResult result = get("/api/v1/warehouses/me");

            verify(warehouseService).getMyWarehouse(false, null);
            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(200);
        }

        @Test
        @DisplayName("지점 역할은 토큰의 warehouseId claim을 창고 ID로 서비스에 넘긴다")
        void passesBranchUserWithWarehouseId() {
            given(warehouseService.getMyWarehouse(true, 10L)).willReturn(branchSummary(true));

            MvcTestResult result = getMyWarehouseAsBranchStaff(10L);

            verify(warehouseService).getMyWarehouse(true, 10L);
            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo("WH-BR-001");
        }

        @Test
        @DisplayName("warehouseId claim이 없으면 창고 ID 없이 서비스에 넘긴다")
        void passesNullWhenWarehouseIdMissing() {
            MvcTestResult result = mvc.get().uri("/api/v1/warehouses/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken("BRANCH_STAFF"))
                    .exchange();

            verify(warehouseService).getMyWarehouse(true, null);
            assertThat(result).hasStatusOk();
        }

        @Test
        @DisplayName("warehouseId claim이 숫자가 아니면 창고 ID 없이 서비스에 넘긴다")
        void passesNullWhenWarehouseIdNotNumber() {
            getMyWarehouseAsBranchStaff("WH-BR-001");

            verify(warehouseService).getMyWarehouse(true, null);
        }

        private MvcTestResult getMyWarehouseAsBranchStaff(Object warehouseId) {
            return mvc.get().uri("/api/v1/warehouses/me")
                    .with(jwt()
                            .jwt(token -> token.claim("role", "BRANCH_STAFF").claim("warehouseId", warehouseId))
                            .authorities(new SimpleGrantedAuthority("ROLE_BRANCH_STAFF")))
                    .exchange();
        }

        @Test
        @DisplayName("소속 창고를 찾지 못하면 404 BRANCH_WAREHOUSE_NOT_FOUND")
        void returnsNotFound() {
            given(warehouseService.getMyWarehouse(anyBoolean(), any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND));

            assertError(get("/api/v1/warehouses/me"), HttpStatus.NOT_FOUND, "BRANCH_WAREHOUSE_NOT_FOUND");
        }
    }

    @Nested
    @DisplayName("창고 등록")
    class CreateWarehouse {

        @Test
        @DisplayName("창고명 앞뒤 공백을 지워 서비스에 넘기고 201을 반환한다")
        void createsWarehouse() {
            given(warehouseService.createWarehouse(any())).willReturn(branchSummary(true));

            MvcTestResult result = postJson("/api/v1/warehouses", """
                    {"name": "  서울 서대문지점  ", "type": "BRANCH", "supplyWarehouseId": 1, "address": "서울특별시 서대문구"}
                    """);

            verify(warehouseService).createWarehouse(
                    new WarehouseCreateRequest("서울 서대문지점", WarehouseType.BRANCH, 1L, "서울특별시 서대문구"));
            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(201);
            assertThat(result).bodyJson().extractingPath("$.data.active").isEqualTo(true);
        }

        @Test
        @DisplayName("필수 값 누락, 길이 초과, 음수 ID는 필드 오류로 400이고 서비스를 호출하지 않는다")
        void rejectsInvalidBody() {
            MvcTestResult result = postJson("/api/v1/warehouses", """
                    {"name": "   ", "supplyWarehouseId": -1, "address": "%s"}
                    """.formatted("가".repeat(201)));

            assertInvalidFields(result, List.of("name", "type", "supplyWarehouseId", "address"));
            verify(warehouseService, never()).createWarehouse(any());
        }

        @Test
        @DisplayName("창고명이 공백 제거 후 50자를 넘으면 400")
        void rejectsTooLongName() {
            MvcTestResult result = postJson("/api/v1/warehouses", """
                    {"name": "%s", "type": "HQ"}
                    """.formatted("가".repeat(51)));

            assertInvalidFields(result, List.of("name"));
        }

        @Test
        @DisplayName("담당 공급 창고가 비활성이면 409 SUPPLY_WAREHOUSE_INACTIVE")
        void returnsConflict() {
            given(warehouseService.createWarehouse(any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.SUPPLY_WAREHOUSE_INACTIVE));

            MvcTestResult result = postJson("/api/v1/warehouses", """
                    {"name": "서대문지점", "type": "BRANCH", "supplyWarehouseId": 1}
                    """);

            assertError(result, HttpStatus.CONFLICT, "SUPPLY_WAREHOUSE_INACTIVE");
        }
    }

    @Nested
    @DisplayName("창고 수정")
    class UpdateWarehouse {

        @Test
        @DisplayName("요청 값을 서비스에 넘기고 200을 반환한다")
        void updatesWarehouse() {
            given(warehouseService.updateWarehouse(eq(102L), any())).willReturn(branchSummary(true));

            MvcTestResult result = putJson("/api/v1/warehouses/102", """
                    {"name": "서울 강남지점", "supplyWarehouseId": 1, "address": "서울특별시 강남구 테헤란로"}
                    """);

            verify(warehouseService).updateWarehouse(102L,
                    new WarehouseUpdateRequest("서울 강남지점", 1L, "서울특별시 강남구 테헤란로"));
            assertThat(result).hasStatusOk();
        }

        @Test
        @DisplayName("요청의 code, type, active는 무시하고 생략한 담당 공급 창고와 주소는 null로 넘긴다")
        void ignoresImmutableFields() {
            given(warehouseService.updateWarehouse(eq(102L), any())).willReturn(branchSummary(true));

            putJson("/api/v1/warehouses/102", """
                    {"name": "서울 강남지점", "code": "WH-BR-999", "type": "HQ", "active": false}
                    """);

            verify(warehouseService).updateWarehouse(102L, new WarehouseUpdateRequest("서울 강남지점", null, null));
        }

        @Test
        @DisplayName("창고명이 없으면 400이고 서비스를 호출하지 않는다")
        void rejectsMissingName() {
            MvcTestResult result = putJson("/api/v1/warehouses/102", "{\"supplyWarehouseId\": 1}");

            assertInvalidFields(result, List.of("name"));
            verify(warehouseService, never()).updateWarehouse(any(), any());
        }

        @Test
        @DisplayName("HQ에 담당 공급 창고를 지정하면 400 INVALID_SUPPLY_WAREHOUSE")
        void returnsBusinessBadRequest() {
            given(warehouseService.updateWarehouse(eq(1L), any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.INVALID_SUPPLY_WAREHOUSE));

            MvcTestResult result = putJson("/api/v1/warehouses/1", "{\"name\": \"서울 창고\", \"supplyWarehouseId\": 2}");

            assertError(result, HttpStatus.BAD_REQUEST, "INVALID_SUPPLY_WAREHOUSE");
            assertThat(result).bodyJson().doesNotHavePath("$.errors");
        }
    }

    @Nested
    @DisplayName("창고 활성 상태 변경")
    class ChangeWarehouseStatus {

        @Test
        @DisplayName("활성 여부를 서비스에 넘기고 200을 반환한다")
        void changesStatus() {
            given(warehouseStatusChangeService.changeWarehouseStatus(eq(102L), any())).willReturn(branchSummary(false));

            MvcTestResult result = patchJson("/api/v1/warehouses/102/status", "{\"active\": false}");

            verify(warehouseStatusChangeService).changeWarehouseStatus(102L, new WarehouseStatusUpdateRequest(false));
            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.active").isEqualTo(false);
        }

        @Test
        @DisplayName("활성 여부가 없으면 400이고 서비스를 호출하지 않는다")
        void rejectsMissingActive() {
            MvcTestResult result = patchJson("/api/v1/warehouses/102/status", "{}");

            assertInvalidFields(result, List.of("active"));
            verify(warehouseStatusChangeService, never()).changeWarehouseStatus(any(), any());
        }

        @Test
        @DisplayName("활성 지점이 있는 HQ 비활성화는 409 WAREHOUSE_HAS_ACTIVE_BRANCHES")
        void returnsConflict() {
            given(warehouseStatusChangeService.changeWarehouseStatus(eq(1L), any()))
                    .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_HAS_ACTIVE_BRANCHES));

            MvcTestResult result = patchJson("/api/v1/warehouses/1/status", "{\"active\": false}");

            assertError(result, HttpStatus.CONFLICT, "WAREHOUSE_HAS_ACTIVE_BRANCHES");
        }

        @Test
        @DisplayName("대기 시간 안에 창고 락을 얻지 못하면 409 LOCK_CONFLICT")
        void returnsLockConflict() {
            given(warehouseStatusChangeService.changeWarehouseStatus(eq(1L), any()))
                    .willThrow(new LockTimeoutException("erp-inventory:lock:warehouse:1"));

            MvcTestResult result = patchJson("/api/v1/warehouses/1/status", "{\"active\": false}");

            assertError(result, HttpStatus.CONFLICT, "LOCK_CONFLICT");
        }
    }
}
