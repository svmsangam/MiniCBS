package com.minicbs.minicbs.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.exception.ApiExceptionHandler;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CorrelationIdFilterTest {

    private static final String HEADER = CorrelationIdFilter.CORRELATION_ID_HEADER;
    private static final String MDC_KEY = CorrelationIdFilter.CORRELATION_ID_MDC_KEY;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private TestController controller;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        MDC.clear();
        controller = new TestController();
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new CorrelationIdFilter(objectMapper))
                .build();
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @ParameterizedTest
    @MethodSource("validCorrelationIds")
    void acceptsValidCallerCorrelationId(String correlationId) throws Exception {
        AtomicReference<String> observedMdc = new AtomicReference<>();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(HEADER, correlationId);
        MockHttpServletResponse response = new MockHttpServletResponse();

        new CorrelationIdFilter(objectMapper).doFilter(request, response,
                (servletRequest, servletResponse) -> observedMdc.set(MDC.get(MDC_KEY)));

        assertEquals(correlationId, observedMdc.get());
        assertEquals(correlationId, response.getHeader(HEADER));
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void generatesUuidAndOverwritesStaleMdcWhenHeaderIsAbsent() throws Exception {
        MDC.put(MDC_KEY, "stale-value");
        AtomicReference<String> observedMdc = new AtomicReference<>();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new CorrelationIdFilter(objectMapper).doFilter(request, response,
                (servletRequest, servletResponse) -> observedMdc.set(MDC.get(MDC_KEY)));

        String responseId = response.getHeader(HEADER);
        assertNotNull(responseId);
        assertEquals(responseId, observedMdc.get());
        assertNotEquals("stale-value", responseId);
        assertEquals(responseId, UUID.fromString(responseId).toString());
        assertNull(MDC.get(MDC_KEY));
    }

    @ParameterizedTest
    @MethodSource("malformedCorrelationIds")
    void rejectsMalformedHeaderWithoutInvokingTheChain(String malformedValue) throws Exception {
        AtomicBoolean chainInvoked = new AtomicBoolean();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(HEADER, malformedValue);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (servletRequest, servletResponse) -> chainInvoked.set(true);

        new CorrelationIdFilter(objectMapper).doFilter(request, response, chain);

        assertFalse(chainInvoked.get());
        assertEquals(400, response.getStatus());
        assertTrue(response.getContentType().startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE));
        String responseId = response.getHeader(HEADER);
        assertNotNull(responseId);
        assertNotEquals(malformedValue, responseId);
        assertEquals(responseId, UUID.fromString(responseId).toString());
        JsonNode body = objectMapper.readTree(response.getContentAsByteArray());
        assertEquals(400, body.get("status").asInt());
        assertEquals("Invalid request", body.get("title").asText());
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void rejectsDuplicateCorrelationHeadersWithAFreshGeneratedId() throws Exception {
        AtomicBoolean chainInvoked = new AtomicBoolean();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(HEADER, "first-id");
        request.addHeader(HEADER, "second-id");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new CorrelationIdFilter(objectMapper).doFilter(request, response,
                (servletRequest, servletResponse) -> chainInvoked.set(true));

        assertFalse(chainInvoked.get());
        assertEquals(400, response.getStatus());
        String responseId = response.getHeader(HEADER);
        assertNotNull(responseId);
        assertEquals(responseId, UUID.fromString(responseId).toString());
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void clearsMdcAndPropagatesWhenChainThrows() {
        AtomicReference<String> observedMdc = new AtomicReference<>();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(HEADER, "exception-id");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThrows(IllegalStateException.class, () -> new CorrelationIdFilter(objectMapper)
                .doFilter(request, response, (servletRequest, servletResponse) -> {
                    observedMdc.set(MDC.get(MDC_KEY));
                    throw new IllegalStateException("boom");
                }));

        assertEquals("exception-id", observedMdc.get());
        assertEquals("exception-id", response.getHeader(HEADER));
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void isolatesMdcAcrossNormalAndExceptionalReusedThreadRequests() throws Exception {
        MvcResult first = mockMvc.perform(get("/test/mdc").header(HEADER, "first-id"))
                .andExpect(status().isOk())
                .andExpect(header().string(HEADER, "first-id"))
                .andExpect(content().string("first-id"))
                .andReturn();
        assertEquals("first-id", controller.lastObservedMdc.get());
        assertNull(MDC.get(MDC_KEY));

        MvcResult second = mockMvc.perform(get("/test/mdc"))
                .andExpect(status().isOk())
                .andExpect(header().exists(HEADER))
                .andReturn();
        String generatedId = second.getResponse().getHeader(HEADER);
        assertNotNull(generatedId);
        assertNotEquals(first.getResponse().getHeader(HEADER), generatedId);
        assertEquals(generatedId, UUID.fromString(generatedId).toString());
        assertEquals(generatedId, second.getResponse().getContentAsString());
        assertNull(MDC.get(MDC_KEY));

        mockMvc.perform(get("/test/mdc-error").header(HEADER, "exception-id"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(HEADER, "exception-id"));
        assertEquals("exception-id", controller.lastObservedMdc.get());
        assertNull(MDC.get(MDC_KEY));

        mockMvc.perform(get("/test/mdc").header(HEADER, "after-exception"))
                .andExpect(status().isOk())
                .andExpect(header().string(HEADER, "after-exception"))
                .andExpect(content().string("after-exception"));
        assertEquals("after-exception", controller.lastObservedMdc.get());
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void malformedRequestDoesNotInvokeBusinessControllerAndNextRequestIsIsolated() throws Exception {
        mockMvc.perform(get("/test/mdc").header(HEADER, "before-malformed"))
                .andExpect(status().isOk());
        int invocationsBefore = controller.invocations.get();

        mockMvc.perform(get("/test/mdc").header(HEADER, "bad id"))
                .andExpect(status().isBadRequest())
                .andExpect(header().exists(HEADER));
        assertEquals(invocationsBefore, controller.invocations.get());
        assertNull(MDC.get(MDC_KEY));

        mockMvc.perform(get("/test/mdc").header(HEADER, "after-malformed"))
                .andExpect(status().isOk())
                .andExpect(header().string(HEADER, "after-malformed"))
                .andExpect(content().string("after-malformed"));
        assertNull(MDC.get(MDC_KEY));
    }

    @Test
    void unexpectedFailureLogContainsRequestCorrelationIdAndDoesNotLeak() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            mockMvc.perform(get("/test/mdc-error").header(HEADER, "logged-exception-id"))
                    .andExpect(status().isInternalServerError());
            mockMvc.perform(get("/test/mdc").header(HEADER, "next-id"))
                    .andExpect(status().isOk());

            assertEquals(1, appender.list.size());
            ILoggingEvent failureLog = appender.list.get(0);
            assertEquals(ch.qos.logback.classic.Level.ERROR, failureLog.getLevel());
            assertTrue(failureLog.getFormattedMessage().contains("outcome=unexpected_failure"));
            assertEquals("logged-exception-id", failureLog.getMDCPropertyMap().get(MDC_KEY));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
        assertNull(MDC.get(MDC_KEY));
    }

    static Stream<String> validCorrelationIds() {
        return Stream.of("a", "A1._-z", "0bc8c6d4-7a8f-4b0e-a7f7-9c29e6f5a1b2", "a".repeat(128));
    }

    static Stream<String> malformedCorrelationIds() {
        return Stream.of("", "   ", "bad id", "bad/id", "bad;id", "caf\u00e9", "a".repeat(129));
    }

    @RestController
    static class TestController {

        private final AtomicReference<String> lastObservedMdc = new AtomicReference<>();
        private final AtomicInteger invocations = new AtomicInteger();

        @GetMapping("/test/mdc")
        String mdcValue() {
            invocations.incrementAndGet();
            String correlationId = MDC.get(MDC_KEY);
            lastObservedMdc.set(correlationId);
            return correlationId;
        }

        @GetMapping("/test/mdc-error")
        String mdcError() {
            invocations.incrementAndGet();
            lastObservedMdc.set(MDC.get(MDC_KEY));
            throw new IllegalStateException("boom");
        }
    }
}
