package com.preber.erpinventory.warehouse.infra.client.procurement.dto.response;

/** Procurement 응답 본문({@code status}, {@code data}). 실패 응답은 Feign이 예외로 바꾼다. */
public record ProcurementResponse<T>(int status, T data) {
}
