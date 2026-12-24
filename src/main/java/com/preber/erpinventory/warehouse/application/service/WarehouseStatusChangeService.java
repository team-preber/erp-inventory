package com.preber.erpinventory.warehouse.application.service;

import com.preber.erpinventory.warehouse.api.dto.request.WarehouseStatusUpdateRequest;
import com.preber.erpinventory.warehouse.api.dto.response.WarehouseSummaryResponse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import com.preber.erpinventory.warehouse.domain.repository.WarehouseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 창고 활성 상태 변경에서 분산 락이 필요한 요청을 가린다.
 * 락은 WarehouseService를 다른 빈에서 호출해야 동작하고 트랜잭션보다 먼저 잡아야 하므로, 트랜잭션이 없는 별도 빈으로 둔다.
 */
@Service
@RequiredArgsConstructor
public class WarehouseStatusChangeService {

    private final WarehouseService warehouseService;
    private final WarehouseRepository warehouseRepository;

    // 구매 주문은 HQ에만 납품되므로 활성화와 BRANCH 변경은 락을 잡지 않는다. Redis 장애의 영향도 받지 않는다.
    public WarehouseSummaryResponse changeWarehouseStatus(Long warehouseId, WarehouseStatusUpdateRequest request) {
        if (request.active() || !isHq(warehouseId)) {
            return warehouseService.changeWarehouseStatus(warehouseId, request);
        }
        return warehouseService.deactivateHqWarehouse(warehouseId);
    }

    // 유형은 바뀌지 않으므로 락 없이 읽는다. 없는 창고의 오류는 WarehouseService가 낸다.
    private boolean isHq(Long warehouseId) {
        return warehouseRepository.findTypeById(warehouseId)
                .filter(type -> type == WarehouseType.HQ)
                .isPresent();
    }
}
