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

        @Schema(description = "활성 여부", example = "true")
        boolean active
) {

    public static WarehouseInternalResponse from(Warehouse warehouse) {
        return new WarehouseInternalResponse(
                warehouse.getId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                warehouse.isActive());
    }
}
