package com.preber.erpinventory.dashboard.infra.client.sales.dto.response;

/**
 * SO-02 응답 중 대시보드가 쓰는 값. 공개 API가 바뀌어 값이 빠지면 0으로 읽지 않도록 래퍼 타입으로 받는다.
 * SO-02의 overdueCount는 요청 상태의 지연도 포함하므로, 대시보드의 지연(도착 대기 중 지연)은 approvedOverdueCount를 쓴다.
 *
 * @param requestedCount       승인 대기(REQUESTED) 발주 수
 * @param approvedCount        도착 대기(APPROVED) 발주 수
 * @param approvedOverdueCount 도착 대기이며 도착 희망일이 서울 기준 오늘 이전인 발주 수
 */
public record SalesOrderOverviewResponse(
        Long requestedCount,
        Long approvedCount,
        Long approvedOverdueCount
) {

    public boolean hasAllCounts() {
        return requestedCount != null && approvedCount != null && approvedOverdueCount != null;
    }
}
