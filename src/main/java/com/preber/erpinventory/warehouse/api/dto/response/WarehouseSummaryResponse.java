package com.preber.erpinventory.warehouse.api.dto.response;

import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "창고 요약 (HQ, BRANCH 공통)")
public record WarehouseSummaryResponse(
        @Schema(description = "창고 ID", example = "102")
        Long id,

        @Schema(description = "창고 코드", example = "WH-BR-001")
        String code,

        @Schema(description = "창고명", example = "서울 강남지점 창고")
        String name,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고)", example = "BRANCH")
        WarehouseType type,

        @Schema(description = "담당 공급 창고 ID (HQ는 null)", example = "1", nullable = true)
        Long supplyWarehouseId,

        @Schema(description = "담당 공급 창고명 (HQ는 null)", example = "서울 창고", nullable = true)
        String supplyWarehouseName,

        @Schema(description = "주소", example = "서울특별시 강남구 테헤란로", nullable = true)
        String address,

        @Schema(description = "활성 여부", example = "true")
        boolean active
) {

    public static WarehouseSummaryResponse from(Warehouse warehouse) {
        Warehouse supplyWarehouse = warehouse.getSupplyWarehouse();
        return new WarehouseSummaryResponse(
                warehouse.getId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                supplyWarehouse == null ? null : supplyWarehouse.getId(),
                supplyWarehouse == null ? null : supplyWarehouse.getName(),
                warehouse.getAddress(),
                warehouse.isActive());
    }
}
