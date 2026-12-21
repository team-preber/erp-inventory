package com.preber.erpinventory.warehouse.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseInternalResponse;
import com.preber.erpinventory.warehouse.application.service.WarehouseService;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 창고 내부 API의 응답 형식, 오류 변환, 역할 검사를 검증한다.
 * 호출 서비스가 사용자 토큰을 전달하므로 모든 역할이 허용되고, 알 수 없는 역할만 막힌다.
 */
@WebMvcTest(WarehouseInternalController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class WarehouseInternalControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private WarehouseService warehouseService;

    private MvcTestResult get(String uri, String token) {
        return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
    }

    @Test
    @DisplayName("비활성 지점 창고도 담당 공급 창고 ID, 이름과 함께 반환하고 주소는 응답에 없다")
    void returnsInactiveBranchWarehouse() {
        given(warehouseService.getWarehouseForInternal(3L)).willReturn(new WarehouseInternalResponse(
                3L, "WH-BR-001", "강남점", WarehouseType.BRANCH, 1L, "서울 권역 창고", false));

        MvcTestResult result = get("/internal/v1/warehouses/3", TOKENS.validToken("BRANCH_STAFF"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.id").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo("WH-BR-001");
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("강남점");
        assertThat(result).bodyJson().extractingPath("$.data.type").isEqualTo("BRANCH");
        assertThat(result).bodyJson().extractingPath("$.data.active").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.supplyWarehouseId").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.supplyWarehouseName").isEqualTo("서울 권역 창고");
        assertThat(result).bodyJson().doesNotHavePath("$.data.address");
    }

    @Test
    @DisplayName("권역 창고는 공급 창고 키를 null로 반환한다")
    void returnsNullSupplyForHq() {
        given(warehouseService.getWarehouseForInternal(1L)).willReturn(new WarehouseInternalResponse(
                1L, "WH-HQ-001", "서울 권역 창고", WarehouseType.HQ, null, null, true));

        MvcTestResult result = get("/internal/v1/warehouses/1", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().hasPathSatisfying("$.data.supplyWarehouseId",
                value -> assertThat(value).isNull());
        assertThat(result).bodyJson().hasPathSatisfying("$.data.supplyWarehouseName",
                value -> assertThat(value).isNull());
    }

    @Test
    @DisplayName("창고가 없으면 404 WAREHOUSE_NOT_FOUND이다. 호출 서비스가 경로 없음과 구분하는 코드다")
    void returnsWarehouseNotFoundCode() {
        given(warehouseService.getWarehouseForInternal(99L))
                .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

        MvcTestResult result = get("/internal/v1/warehouses/99", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("WAREHOUSE_NOT_FOUND");
    }

    @Test
    @DisplayName("명세에 없는 역할의 토큰은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
    void rejectsTokenWithoutKnownRole() {
        MvcTestResult result = get("/internal/v1/warehouses/3", TOKENS.validToken("GUEST"));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(warehouseService);
    }
}
