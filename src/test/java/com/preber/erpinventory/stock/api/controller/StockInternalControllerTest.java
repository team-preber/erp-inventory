package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.stock.api.dto.response.StockQuantityInternalResponse;
import com.preber.erpinventory.stock.application.service.StockService;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고 내부 API의 요청 검증, 응답 형식, 오류 변환, 역할 검사를 검증한다.
 * 호출 서비스가 사용자 토큰을 전달하므로 모든 역할이 허용되고, 알 수 없는 역할만 막힌다.
 */
@WebMvcTest(StockInternalController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class StockInternalControllerTest {

    private static final String URI = "/internal/v1/stocks/batch";
    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private StockService stockService;

    private MvcTestResult post(String body, String token) {
        return mvc.post().uri(URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    @Test
    @DisplayName("요청한 부품마다 부품 ID와 현재고를 반환한다")
    void returnsQuantitiesPerItem() {
        given(stockService.getStockQuantities(1L, List.of(214L, 215L))).willReturn(List.of(
                new StockQuantityInternalResponse(214L, 12), new StockQuantityInternalResponse(215L, 0)));

        MvcTestResult result = post("{\"warehouseId\":1,\"itemIds\":[214,215]}", TOKENS.validToken("HQ_STAFF"));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data[0].itemId").isEqualTo(214);
        assertThat(result).bodyJson().extractingPath("$.data[0].currentQuantity").isEqualTo(12);
        assertThat(result).bodyJson().extractingPath("$.data[1].itemId").isEqualTo(215);
        assertThat(result).bodyJson().extractingPath("$.data[1].currentQuantity").isEqualTo(0);
    }

    @Test
    @DisplayName("itemIds가 비어 있으면 400 INVALID_INPUT_VALUE이며 서비스를 호출하지 않는다")
    void rejectsEmptyItemIds() {
        MvcTestResult result = post("{\"warehouseId\":1,\"itemIds\":[]}", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        verifyNoInteractions(stockService);
    }

    @Test
    @DisplayName("창고가 없으면 404 WAREHOUSE_NOT_FOUND이다")
    void returnsWarehouseNotFoundCode() {
        given(stockService.getStockQuantities(99L, List.of(214L)))
                .willThrow(new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND));

        MvcTestResult result = post("{\"warehouseId\":99,\"itemIds\":[214]}", TOKENS.validToken("ADMIN"));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("WAREHOUSE_NOT_FOUND");
    }

    @Test
    @DisplayName("명세에 없는 역할의 토큰은 403 ACCESS_DENIED이며 서비스를 호출하지 않는다")
    void rejectsTokenWithoutKnownRole() {
        MvcTestResult result = post("{\"warehouseId\":1,\"itemIds\":[214]}", TOKENS.validToken("GUEST"));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(stockService);
    }
}
