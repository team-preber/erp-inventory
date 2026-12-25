package com.preber.erpinventory.stock.infra.messaging.item.dto;

import java.util.Objects;

/** 부품 이벤트의 내용. 변경분이 아니라 변경 후 전체 값이다. */
public record ItemEventPayload(String sku, String itemName, Long categoryId, Long safetyQuantity, Boolean active) {

    // 빠진 값은 다시 받아도 같으므로 변환 단계에서 막아 바로 DLT로 보낸다.
    public ItemEventPayload {
        Objects.requireNonNull(sku, "sku은(는) 필수입니다.");
        Objects.requireNonNull(itemName, "itemName은(는) 필수입니다.");
        Objects.requireNonNull(categoryId, "categoryId은(는) 필수입니다.");
        Objects.requireNonNull(safetyQuantity, "safetyQuantity은(는) 필수입니다.");
        Objects.requireNonNull(active, "active은(는) 필수입니다.");
    }
}
