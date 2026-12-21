package com.preber.erpinventory.stock.api.dto.response;

/**
 * 재고 상태. 저장하지 않고 현재고와 부품 안전재고로 계산한다.
 * 선언 순서가 상태 정렬 순서(없음, 부족, 정상, 과잉)다. 판정 순서와는 다르다.
 */
public enum StockStatus {
    OUT_OF_STOCK, LOW, NORMAL, OVERSTOCK;

    private static final double OVERSTOCK_RATIO = 2.5;

    // 없음, 부족, 과잉, 정상 순서로 처음 맞는 상태. 안전재고가 0이고 현재고가 양수면 정상이다.
    public static StockStatus of(long currentQuantity, long safetyQuantity) {
        if (currentQuantity == 0) {
            return OUT_OF_STOCK;
        }
        if (currentQuantity < safetyQuantity) {
            return LOW;
        }
        if (safetyQuantity > 0 && currentQuantity > safetyQuantity * OVERSTOCK_RATIO) {
            return OVERSTOCK;
        }
        return NORMAL;
    }

    // 부족 집계와 부족 필터의 기준. 상태 뱃지와 달리 현재고 0도 안전재고 미만이면 부족이고, 안전재고가 0이면 부족이 아니다.
    public static boolean isShortage(long currentQuantity, long safetyQuantity) {
        return currentQuantity < safetyQuantity;
    }
}
