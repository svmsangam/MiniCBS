package com.minicbs.minicbs.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.minicbs.minicbs.customer.exception.CustomerNotFoundException;
import com.minicbs.minicbs.customer.exception.CustomerVersionConflictException;
import com.minicbs.minicbs.account.exception.AccountConflictException;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.operations.logging.OperationLog;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionNotFoundException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidationFailure(MethodArgumentNotValidException exception) {
        logRejectedRequest("validation_failed");
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", "Request validation failed.");
        problem.setProperty("errors", exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage()).toList());
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableRequest(HttpMessageNotReadableException exception) {
        logRejectedRequest("unreadable_request");
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", "Request body is invalid or contains an unsupported value.");
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ProblemDetail handleCustomerNotFound(CustomerNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "Customer not found", exception.getMessage());
    }

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(AccountNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", exception.getMessage());
    }

    @ExceptionHandler(AccountConflictException.class)
    public ProblemDetail handleAccountConflict(AccountConflictException exception) {
        return problem(HttpStatus.CONFLICT, "Account update conflict", exception.getMessage());
    }

    @ExceptionHandler(TransactionValidationException.class)
    public ProblemDetail handleTransactionValidation(TransactionValidationException exception) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid transaction", exception.getMessage());
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ProblemDetail handleTransactionNotFound(TransactionNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "Transaction not found", exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleArgumentTypeMismatch(MethodArgumentTypeMismatchException exception) {
        logRejectedRequest("invalid_argument_type");
        return problem(HttpStatus.BAD_REQUEST, "Invalid request",
                "Request parameter or path value is invalid.");
    }

    @ExceptionHandler(TransactionConflictException.class)
    public ProblemDetail handleTransactionConflict(TransactionConflictException exception) {
        return problem(HttpStatus.CONFLICT, "Transaction conflict", exception.getMessage());
    }

    @ExceptionHandler({CustomerVersionConflictException.class, OptimisticLockingFailureException.class,
            jakarta.persistence.OptimisticLockException.class})
    public ProblemDetail handleCustomerVersionConflict(Exception exception) {
        if (!(exception instanceof CustomerVersionConflictException)) {
            logRejectedRequest("version_conflict");
        }
        return problem(HttpStatus.CONFLICT, "Customer update conflict",
                "The customer was changed by another request. Reload the current profile and retry.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpectedException(Exception exception) {
        HttpServletRequest request = currentRequest();
        if (request != null) {
            logger.error("operation=request.handle outcome=unexpected_failure method={} path={}",
                    request.getMethod(), request.getRequestURI(), exception);
        } else {
            logger.error("operation=request.handle outcome=unexpected_failure", exception);
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred.");
        problem.setTitle("Internal server error");
        return problem;
    }

    private void logRejectedRequest(String reason) {
        HttpServletRequest request = currentRequest();
        String details = "reason=" + reason;
        if (request != null) {
            details += " method=" + request.getMethod() + " path=" + request.getRequestURI();
        }
        OperationLog.warn(logger, "request.handle", "rejected", details);
    }

    private HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
