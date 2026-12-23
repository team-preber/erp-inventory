package com.preber.erpinventory.stock.infra.client.item.dto.response;

// 대분류면 parentCategoryId가 null이다.
public record CategoryResponse(Long id, Long parentCategoryId) {
}
