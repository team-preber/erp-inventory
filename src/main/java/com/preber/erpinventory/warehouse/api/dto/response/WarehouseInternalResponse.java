package com.preber.erpinventory.warehouse.api.dto.response;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "서비스 간 창고 조회 응답")
public record WarehouseInternalResponse(
        @Schema(description = "창고 ID", example = "3")
        Long id,

        @Schema(description = "창고 코드", example = "WH-BR-001")
        String code,

        @Schema(description = "창고명", example = "강남점")
        String name,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고)", example = "BRANCH")
        WarehouseType type,

        @Schema(description = "담당 공급 창고 ID. 지점 창고만 있고 권역 창고(HQ)는 null", example = "1", nullable = true)
        Long supplyWarehouseId,

        @Schema(description = "담당 공급 창고명. 지점 창고만 있고 권역 창고(HQ)는 null", example = "서울 권역 창고", nullable = true)
        String supplyWarehouseName,

        @Schema(description = "활성 여부", example = "true")
        boolean active
) {

    // 공급 창고는 지연 로딩이므로 트랜잭션 안에서 만든다.
    public static WarehouseInternalResponse from(Warehouse warehouse) {
        Warehouse supplyWarehouse = warehouse.getSupplyWarehouse();
        return new WarehouseInternalResponse(
                warehouse.getId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                supplyWarehouse == null ? null : supplyWarehouse.getId(),
                supplyWarehouse == null ? null : supplyWarehouse.getName(),
                warehouse.isActive());
    }
}
