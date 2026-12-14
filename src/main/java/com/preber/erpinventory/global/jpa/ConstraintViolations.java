package com.preber.erpinventory.global.jpa;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** DB 제약 위반 예외가 특정 제약에서 발생했는지 확인한다. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ConstraintViolations {

    public static boolean isViolationOf(DataIntegrityViolationException exception, String constraintName) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation
                    && violation.getConstraintName() != null
                    && violation.getConstraintName().equalsIgnoreCase(constraintName)) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
