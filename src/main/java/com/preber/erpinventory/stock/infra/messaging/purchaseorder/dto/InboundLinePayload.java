package com.preber.erpinventory.stock.infra.messaging.purchaseorder.dto;

import java.util.Objects;

/**
 * 입고 명령의 라인.
 *
 * @param itemSku 재고 행이 없는 부품의 행을 만들 때 쓰는 부품 코드
 */
public record InboundLinePayload(Integer lineNumber, Long itemId, String itemSku, Long quantity) {

    // 빠진 값은 다시 받아도 같으므로 변환 단계에서 막아 바로 DLT로 보낸다.
    public InboundLinePayload {
        Objects.requireNonNull(lineNumber, "lineNumber은(는) 필수입니다.");
        Objects.requireNonNull(itemId, "itemId은(는) 필수입니다.");
        Objects.requireNonNull(itemSku, "itemSku은(는) 필수입니다.");
        Objects.requireNonNull(quantity, "quantity은(는) 필수입니다.");
    }
}
