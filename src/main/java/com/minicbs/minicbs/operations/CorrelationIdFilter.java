package com.minicbs.minicbs.operations;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Enumeration;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Assigns a correlation ID to every synchronous HTTP request and exposes it to
 * diagnostic logs through SLF4J MDC. The value is tracing metadata only and is
 * never used as an actor identity or authorization input.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CORRELATION_ID_MDC_KEY = "correlationId";

    private static final Pattern VALID_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    private final ObjectMapper objectMapper;

    public CorrelationIdFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String suppliedCorrelationId = request.getHeader(CORRELATION_ID_HEADER);
        boolean malformed = isMalformed(request, suppliedCorrelationId);
        String correlationId = (suppliedCorrelationId == null || malformed)
                ? UUID.randomUUID().toString()
                : suppliedCorrelationId;

        MDC.put(CORRELATION_ID_MDC_KEY, correlationId);
        try {
            response.setHeader(CORRELATION_ID_HEADER, correlationId);
            if (malformed) {
                writeMalformedHeaderResponse(response);
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(CORRELATION_ID_MDC_KEY);
        }
    }

    private boolean isMalformed(HttpServletRequest request, String suppliedCorrelationId) {
        if (suppliedCorrelationId == null) {
            return false;
        }
        Enumeration<String> headerValues = request.getHeaders(CORRELATION_ID_HEADER);
        if (headerValues != null && headerValues.hasMoreElements()) {
            headerValues.nextElement();
            if (headerValues.hasMoreElements()) {
                return true;
            }
        }
        return !VALID_CORRELATION_ID.matcher(suppliedCorrelationId).matches();
    }

    private void writeMalformedHeaderResponse(HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, CORRELATION_ID_HEADER + " header is malformed.");
        problem.setTitle("Invalid request");
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
