package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Schema(description = "현장 출고 등록 요청")
public record FieldOutboundRequest(
        @Schema(description = "출고 사유 (REPAIR: 수리, REPLACEMENT: 교체, INSPECTION: 점검, OTHER: 기타)", example = "REPAIR")
        @NotNull(message = "출고 사유를 선택해 주세요.")
        FieldOutboundReason reason,

        @Schema(description = "메모 (최대 200자, 사유가 OTHER면 공백 제외 필수)", example = "12가 3456 브레이크 수리", nullable = true)
        @Size(max = 200, message = "메모는 200자 이하여야 합니다.")
        String memo,

        @Schema(description = "출고 품목 (1~100개, 같은 부품은 한 줄로)")
        @NotEmpty(message = "출고할 부품을 추가해 주세요.")
        @Size(max = 100, message = "출고 품목은 100개 이하여야 합니다.")
        List<@NotNull(message = "출고 품목을 입력해 주세요.") @Valid FieldOutboundLineRequest> lines
) {

    // 형식 검증을 통과한 요청의 업무 규칙. 기타 사유의 메모와 부품 중복을 확인한다.
    public void validate() {
        reason.validateMemo(memo);
        Set<Long> itemIds = new HashSet<>();
        for (FieldOutboundLineRequest line : lines) {
            if (!itemIds.add(line.itemId())) {
                throw new StockException(StockErrorCode.FIELD_OUTBOUND_ITEM_DUPLICATED);
            }
        }
    }
}
