package com.preber.erpinventory.warehouse.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "창고 상세")
public record WarehouseResponse(
        @Schema(description = "창고 ID", example = "1")
        Long id,

        @Schema(description = "창고 코드", example = "WH-HQ-001")
        String code,

        @Schema(description = "창고명", example = "서울 창고")
        String name,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고)", example = "HQ")
        WarehouseType type,

        @Schema(description = "담당 공급 창고 ID (HQ는 null)", example = "1", nullable = true)
        Long supplyWarehouseId,

        @Schema(description = "담당 공급 창고 코드 (HQ는 null)", example = "WH-HQ-001", nullable = true)
        String supplyWarehouseCode,

        @Schema(description = "담당 공급 창고명 (HQ는 null)", example = "서울 창고", nullable = true)
        String supplyWarehouseName,

        @Schema(description = "주소", example = "서울특별시 영등포구", nullable = true)
        String address,

        @Schema(description = "활성 여부", example = "true")
        boolean active,

        @Schema(description = "담당 지점 창고 수 (HQ 전용, 활성과 비활성 포함, BRANCH 응답에는 필드 없음)",
                example = "37", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long branchCount
) {

    // branchCount는 HQ에만 넣고 BRANCH는 null로 넘겨 응답에서 뺀다.
    public static WarehouseResponse of(Warehouse warehouse, Long branchCount) {
        Warehouse supplyWarehouse = warehouse.getSupplyWarehouse();
        return new WarehouseResponse(
                warehouse.getId(),
                warehouse.getCode(),
                warehouse.getName(),
                warehouse.getType(),
                supplyWarehouse == null ? null : supplyWarehouse.getId(),
                supplyWarehouse == null ? null : supplyWarehouse.getCode(),
                supplyWarehouse == null ? null : supplyWarehouse.getName(),
                warehouse.getAddress(),
                warehouse.isActive(),
                branchCount);
    }
}
