package com.minicbs.minicbs.exception;

import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionNotFoundException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void transactionValidationMapsToBadRequest() {
        ProblemDetail problem = handler.handleTransactionValidation(
                new TransactionValidationException("Amount is invalid."));

        assertEquals(HttpStatus.BAD_REQUEST.value(), problem.getStatus());
    }

    @Test
    void transactionConflictMapsToConflict() {
        ProblemDetail problem = handler.handleTransactionConflict(
                new TransactionConflictException("Deposit would exceed balance precision."));

        assertEquals(HttpStatus.CONFLICT.value(), problem.getStatus());
    }

    @Test
    void transactionNotFoundMapsToNotFound() {
        ProblemDetail problem = handler.handleTransactionNotFound(new TransactionNotFoundException(999L));

        assertEquals(HttpStatus.NOT_FOUND.value(), problem.getStatus());
    }

    @Test
    void argumentTypeMismatchMapsToBadRequest() {
        ProblemDetail problem = handler.handleArgumentTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Long.class, "id", null, null));

        assertEquals(HttpStatus.BAD_REQUEST.value(), problem.getStatus());
    }
}
