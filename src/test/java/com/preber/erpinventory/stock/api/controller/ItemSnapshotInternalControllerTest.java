package com.preber.erpinventory.stock.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotBatchRequest;
import com.preber.erpinventory.stock.api.dto.request.ItemSnapshotSyncRequest;
import com.preber.erpinventory.stock.application.item.ItemSnapshotService;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@WebMvcTest(ItemSnapshotInternalController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpSecurityAutoConfiguration.class})
class ItemSnapshotInternalControllerTest {

    private static final TestTokenFactory TOKENS = TestTokenFactory.fromTestKeys();
    private static final String URI = "/internal/v1/item-snapshots/batch";
    private static final String ITEM = "{\"itemId\":601,\"sku\":\"EN-FLT-001\",\"itemName\":\"필터\",\"categoryId\":12,"
            + "\"safetyQuantity\":7,\"active\":true,\"sourceVersion\":2}";
    private static final String PREVIOUS_ITEM = "{\"itemId\":601,\"itemName\":\"필터\",\"safetyQuantity\":7,\"active\":true,\"sourceVersion\":2}";
    private static final String BODY = "{\"items\":[" + ITEM + "]}";

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ItemSnapshotService itemSnapshotService;

    @Test
    @DisplayName("부품 스냅샷 배치를 서비스에 넘기고 처리한 요청 건수를 반환한다")
    void appliesBatch() {
        given(itemSnapshotService.syncBatch(any())).willReturn(1L);

        MvcTestResult result = post(BODY, "ADMIN");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data").isEqualTo(1);
        verify(itemSnapshotService).syncBatch(new ItemSnapshotBatchRequest(List.of(
                new ItemSnapshotSyncRequest(601L, "EN-FLT-001", "필터", 12L, 7L, true, 2L))));
    }

    @Test
    @DisplayName("배포 순서 때문에 부품 코드와 분류 없이 와도 받고 빈 값으로 넘긴다")
    void acceptsBatchWithoutFilterValues() {
        given(itemSnapshotService.syncBatch(any())).willReturn(1L);

        MvcTestResult result = post("{\"items\":[" + PREVIOUS_ITEM + "]}", "ADMIN");

        assertThat(result).hasStatus(HttpStatus.OK);
        verify(itemSnapshotService).syncBatch(new ItemSnapshotBatchRequest(List.of(
                new ItemSnapshotSyncRequest(601L, null, "필터", null, 7L, true, 2L))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
    @DisplayName("Item 쓰기 권한을 가진 본사 역할의 요청을 허용한다")
    void allowsHqRoles(String role) {
        given(itemSnapshotService.syncBatch(any())).willReturn(1L);

        assertThat(post(BODY, role)).hasStatus(HttpStatus.OK);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF", "GUEST"})
    @DisplayName("지점 및 명세에 없는 역할은 스냅샷을 변경할 수 없다")
    void rejectsOtherRoles(String role) {
        MvcTestResult result = post(BODY, role);

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCESS_DENIED");
        verifyNoInteractions(itemSnapshotService);
    }

    @Test
    @DisplayName("인증 없이 스냅샷을 변경할 수 없다")
    void rejectsUnauthenticatedRequest() {
        MvcTestResult result = mvc.post().uri(URI).contentType(MediaType.APPLICATION_JSON).content(BODY).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(itemSnapshotService);
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {
            "{}",
            "{\"items\":[]}",
            "{\"items\":[null]}",
            "{\"items\":[{\"itemId\":0,\"itemName\":\"필터\",\"safetyQuantity\":7,\"active\":true,\"sourceVersion\":2}]}",
            "{\"items\":[{\"itemId\":1,\"itemName\":\"\",\"safetyQuantity\":7,\"active\":true,\"sourceVersion\":2}]}",
            "{\"items\":[{\"itemId\":1,\"itemName\":\"필터\",\"safetyQuantity\":-1,\"active\":true,\"sourceVersion\":2}]}",
            "{\"items\":[{\"itemId\":1,\"itemName\":\"필터\",\"safetyQuantity\":7,\"sourceVersion\":2}]}",
            "{\"items\":[{\"itemId\":1,\"itemName\":\"필터\",\"safetyQuantity\":7,\"active\":true}]}",
            "{\"items\":[{\"itemId\":1,\"itemName\":\"필터\",\"safetyQuantity\":7,\"active\":true,\"sourceVersion\":-1}]}"
    })
    @DisplayName("잘못된 배치 요청을 400으로 거부한다")
    void rejectsInvalidBatch(String body) {
        MvcTestResult result = post(body, "ADMIN");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        verifyNoInteractions(itemSnapshotService);
    }

    @Test
    @DisplayName("1,000건을 초과하는 배치 요청은 400으로 거부한다")
    void rejectsOversizedBatch() {
        String body = "{\"items\":[" + String.join(",", Collections.nCopies(1001, ITEM)) + "]}";

        MvcTestResult result = post(body, "ADMIN");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INVALID_INPUT_VALUE");
        verifyNoInteractions(itemSnapshotService);
    }

    private MvcTestResult post(String body, String role) {
        return mvc.post().uri(URI)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.validToken(role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
