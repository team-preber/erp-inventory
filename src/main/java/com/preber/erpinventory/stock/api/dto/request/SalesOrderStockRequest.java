package com.preber.erpinventory.stock.api.dto.request;

import com.preber.erpinventory.stock.exception.StockErrorCode;
import com.preber.erpinventory.stock.exception.StockException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 판매 주문 출고, 입고 재고 반영 요청. 출고와 입고가 같은 모양이며 같은 주문의 재시도는 같은 본문으로 보낸다.
 */
@Schema(description = "판매 주문 재고 반영 요청. 같은 주문의 재시도는 같은 본문으로 보낸다")
public record SalesOrderStockRequest(
        @Schema(description = "판매 주문 ID (Sales). 주문마다 출고와 입고를 한 번씩만 반영한다", example = "31",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "판매 주문 ID는 필수입니다.")
        @Positive(message = "판매 주문 ID는 양수여야 합니다.")
        Long salesOrderId,

        @Schema(description = "판매 주문 번호. 원장의 원천 번호로 남긴다", example = "SO-2026-0001",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "판매 주문 번호는 필수입니다.")
        @Size(max = 50, message = "판매 주문 번호는 50자 이하여야 합니다.")
        String orderNumber,

        @Schema(description = "창고 ID (출고는 출고 창고, 입고는 지점 창고)", example = "1",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "창고를 선택해 주세요.")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long warehouseId,

        @Schema(description = "처리 사용자 ID (출고는 승인자, 입고는 도착 확인자)", example = "7",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "처리 사용자 ID는 필수입니다.")
        @Positive(message = "처리 사용자 ID는 양수여야 합니다.")
        Long actorUserId,

        @Schema(description = "메모 (입고는 도착 메모, 출고는 null, 최대 500자)", example = "박스 1개 파손", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String memo,

        @Schema(description = "주문 라인 목록. 라인 번호와 부품은 중복될 수 없다", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "주문 라인을 하나 이상 보내 주세요.")
        @Size(max = 100, message = "주문 라인은 100개 이하여야 합니다.")
        List<@NotNull(message = "주문 라인은 필수입니다.") @Valid SalesOrderStockLineRequest> lines
) {

    // 형식 검증을 통과한 요청의 업무 규칙. 라인 번호와 부품은 주문 안에서 한 번씩만 나와야 한다.
    public void validateDistinctLines() {
        Set<Integer> lineNumbers = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        for (SalesOrderStockLineRequest line : lines) {
            if (!lineNumbers.add(line.lineNumber()) || !itemIds.add(line.itemId())) {
                throw new StockException(StockErrorCode.SALES_ORDER_LINE_DUPLICATED);
            }
        }
    }
}
