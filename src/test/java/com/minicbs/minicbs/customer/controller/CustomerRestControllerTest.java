package com.minicbs.minicbs.customer.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.time.Instant;

@SpringBootTest
@AutoConfigureMockMvc
class CustomerRestControllerTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CustomerRepository customerRepository;

    @BeforeEach
    void clearCustomers() { customerRepository.deleteAll(); }

    @AfterEach
    void removeTestCustomers() { customerRepository.deleteAll(); }

    @Test
    void createsAndRetrievesCustomerWithLocationServerStatusTimestampsAndVersion() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON).content("""
                        {"firstName":"Alex","middleName":"Taylor","lastName":"Morgan","address":"42 Example Street","email":"alex@example.test","phoneNumber":"+1-555-0100"}
                        """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty()).andExpect(jsonPath("$.middleName").value("Taylor"))
                .andExpect(jsonPath("$.address").value("42 Example Street")).andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        String location = result.getResponse().getHeader("Location");
        assertNotNull(location);
        assertEquals("/api/customers/" + created.get("id").asLong(), location);
        mockMvc.perform(get(location)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void rejectsRegistrationStatusRegardlessOfValue() throws Exception {
        for (String suppliedStatus : new String[]{"ACTIVE", "INACTIVE", "SUSPENDED"}) {
            mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON).content("""
                            {"firstName":"Alex","lastName":"Morgan","status":"%s"}
                            """.formatted(suppliedStatus)))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, customerRepository.count());
    }

    @Test
    void rejectsInvalidRegistrationAndUnknownIdentifiers() throws Exception {
        mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\" \",\"lastName\":\"Morgan\",\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.title").value("Invalid request"));
        mockMvc.perform(get("/api/customers/999999999")).andExpect(status().isNotFound());
        mockMvc.perform(put("/api/customers/999999999").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\",\"status\":\"ACTIVE\",\"version\":0}"))
                .andExpect(status().isNotFound());
        assertEquals(0, customerRepository.count());
    }

    @Test
    void updatesProfileAndAllowsStatusChangeThroughUpdateOnly() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        long id = created.get("id").asLong();
        String createdAt = created.get("createdAt").asText();
        mockMvc.perform(put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"firstName":"Alexandra","lastName":"Morgan","middleName":"Taylor","status":"INACTIVE","version":0}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.createdAt").value(createdAt)).andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.firstName").value("Alexandra"));
    }

    @Test
    void rejectsInvalidUpdateStatusAndFieldsWithoutChangingStoredProfile() throws Exception {
        MvcResult createdResult = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\"}"))
                .andExpect(status().isCreated()).andReturn();
        long id = objectMapper.readTree(createdResult.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"firstName":"Alex","lastName":"Morgan","status":"SUSPENDED","version":0}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"firstName":" ","lastName":"Morgan","status":"INACTIVE","version":0}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/customers/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Alex"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void rejectsVersionAlreadyStaleAtLoadWithoutChangingCurrentProfile() throws Exception {
        MvcResult createdResult = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode created = objectMapper.readTree(createdResult.getResponse().getContentAsString());
        long id = created.get("id").asLong();

        Customer winner = customerRepository.findById(id).orElseThrow();
        winner.setFirstName("Winner");
        winner.setAddress("Winner address");
        winner.setStatus(CustomerStatus.INACTIVE);
        winner.setUpdatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        customerRepository.saveAndFlush(winner);
        String winningUpdatedAt = winner.getUpdatedAt().toString();

        mockMvc.perform(put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"firstName":"Loser","lastName":"Morgan","address":"Losing address","status":"ACTIVE","version":0}
                        """))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/customers/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Winner"))
                .andExpect(jsonPath("$.address").value("Winner address"))
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.updatedAt").value(winningUpdatedAt))
                .andExpect(jsonPath("$.version").value(1));
    }
}
