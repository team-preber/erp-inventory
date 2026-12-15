package com.preber.erpinventory.stock.infra.client.item.dto.response;

/** Item 응답 본문({@code status}, {@code data}). 실패 응답은 Feign이 예외로 바꾼다. */
public record ItemServiceResponse<T>(int status, T data) {
}
