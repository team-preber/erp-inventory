package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;
import java.time.Instant;

/**
 * 현장 출고 작업 번호(WO) 하나의 집계. 한 번의 현장 출고 등록이 작업 번호 하나를 공유한다.
 *
 * @param workOrderNumber 작업 번호 (stock_movements.reference_number)
 * @param reason          현장 출고 사유 (FieldOutboundReason 이름). 등록마다 사유가 하나다
 * @param firstCreatedAt  작업 번호의 가장 이른 기록 시각. 대시보드는 이 시각의 서울 날짜로 기간을 나눈다
 * @param totalQuantity   출고 수량 합 (-delta_quantity의 합)
 * @param totalAmount     출고 금액 합 (-delta_quantity x unit_price의 합)
 */
public record FieldOutboundWorkOrderQueryDto(String workOrderNumber, String reason, Instant firstCreatedAt,
                                             long totalQuantity, long totalAmount) {

    @QueryProjection
    public FieldOutboundWorkOrderQueryDto {
    }
}
