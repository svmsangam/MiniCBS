package com.minicbs.minicbs.operations;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
class CorrelationIdFilterWebTest {

    private static final String HEADER = CorrelationIdFilter.CORRELATION_ID_HEADER;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void applicationFilterAcceptsAndPropagatesCallerCorrelationId() throws Exception {
        mockMvc.perform(get("/health").header(HEADER, "health-check-42"))
                .andExpect(status().isOk())
                .andExpect(header().string(HEADER, "health-check-42"))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void applicationFilterGeneratesCorrelationIdWhenHeaderIsAbsent() throws Exception {
        MvcResult result = mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists(HEADER))
                .andReturn();
        String correlationId = result.getResponse().getHeader(HEADER);
        assertNotNull(correlationId);
        assertEquals(correlationId, UUID.fromString(correlationId).toString());
    }

    @Test
    void applicationFilterRejectsMalformedHeader() throws Exception {
        MvcResult result = mockMvc.perform(get("/health").header(HEADER, "invalid header"))
                .andExpect(status().isBadRequest())
                .andExpect(header().exists(HEADER))
                .andReturn();
        String correlationId = result.getResponse().getHeader(HEADER);
        assertNotNull(correlationId);
        assertEquals(correlationId, UUID.fromString(correlationId).toString());
        assertNotEquals("invalid header", correlationId);
    }
}
