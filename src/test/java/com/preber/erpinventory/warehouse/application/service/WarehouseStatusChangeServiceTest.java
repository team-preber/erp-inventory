package com.preber.erpinventory.warehouse.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseSummaryResponse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 어떤 요청이 창고 락을 잡는지 검증한다. 락 키와 실제 대기는 WarehouseDeactivationLockTest가 맡는다. */
@ExtendWith(MockitoExtension.class)
class WarehouseStatusChangeServiceTest {

    private static final WarehouseStatusUpdateRequest ACTIVATE = new WarehouseStatusUpdateRequest(true);
    private static final WarehouseStatusUpdateRequest DEACTIVATE = new WarehouseStatusUpdateRequest(false);
    private static final WarehouseSummaryResponse RESPONSE = new WarehouseSummaryResponse(
            1L, "WH-HQ-001", "서울 창고", WarehouseType.HQ, null, null, null, false);

    @Mock
    private WarehouseService warehouseService;

    @Mock
    private WarehouseRepository warehouseRepository;

    @InjectMocks
    private WarehouseStatusChangeService service;

    @Test
    @DisplayName("HQ 비활성화는 창고 락을 잡는 메서드로 처리한다")
    void deactivatesHqWithLock() {
        given(warehouseRepository.findTypeById(1L)).willReturn(Optional.of(WarehouseType.HQ));
        given(warehouseService.deactivateHqWarehouse(1L)).willReturn(RESPONSE);

        assertThat(service.changeWarehouseStatus(1L, DEACTIVATE)).isEqualTo(RESPONSE);
        verify(warehouseService, never()).changeWarehouseStatus(any(), any());
    }

    @Test
    @DisplayName("활성화는 락을 잡지 않는다")
    void activatesWithoutLock() {
        given(warehouseService.changeWarehouseStatus(1L, ACTIVATE)).willReturn(RESPONSE);

        assertThat(service.changeWarehouseStatus(1L, ACTIVATE)).isEqualTo(RESPONSE);
        verify(warehouseService, never()).deactivateHqWarehouse(any());
    }

    @Test
    @DisplayName("BRANCH 비활성화는 락을 잡지 않는다")
    void deactivatesBranchWithoutLock() {
        given(warehouseRepository.findTypeById(1L)).willReturn(Optional.of(WarehouseType.BRANCH));
        given(warehouseService.changeWarehouseStatus(1L, DEACTIVATE)).willReturn(RESPONSE);

        assertThat(service.changeWarehouseStatus(1L, DEACTIVATE)).isEqualTo(RESPONSE);
        verify(warehouseService, never()).deactivateHqWarehouse(any());
    }
}
