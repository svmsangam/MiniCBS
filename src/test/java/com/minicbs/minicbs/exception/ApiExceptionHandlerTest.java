package com.minicbs.minicbs.exception;

import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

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
}
