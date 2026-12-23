package com.preber.erpinventory.stock.domain.repository;

import java.time.LocalDate;

public record DailyMovementCountQueryDto(LocalDate day, long count) {
}
