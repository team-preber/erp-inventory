package com.preber.erpinventory.stock.infra.client.item.dto.request;

import java.util.List;

/** 부품 일괄 조회 요청. 양수 ID 1개 이상. 중복 ID는 Item이 한 번만 반환한다. */
public record ItemBatchRequest(List<Long> itemIds) {
}
