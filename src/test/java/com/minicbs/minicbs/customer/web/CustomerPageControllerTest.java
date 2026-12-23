package com.minicbs.minicbs.customer.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
class CustomerPageControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CustomerRepository customerRepository;

    @BeforeEach
    void clearCustomers() { customerRepository.deleteAll(); }

    @AfterEach
    void removeTestCustomers() { customerRepository.deleteAll(); }

    @Test
    void registrationPageHasNoStatusControlAndUsesItsJspView() throws Exception {
        mockMvc.perform(get("/customers/new"))
                .andExpect(status().isOk()).andExpect(view().name("customers/new"))
                .andExpect(model().attributeExists("customerForm"));

        String registrationJsp = Files.readString(Path.of("src/main/webapp/WEB-INF/jsp/customers/new.jsp"));
        assertFalse(registrationJsp.contains("path=\"status\""));
        assertFalse(registrationJsp.contains("name=\"status\""));
    }

    @Test
    void registrationRedirectsToDetailsAndShowsProfileStatusAndTimestamps() throws Exception {
        MvcResult postResult = mockMvc.perform(post("/customers").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("firstName", "Alex").param("middleName", "Taylor").param("lastName", "Morgan")
                        .param("address", "42 Example Street").param("email", "alex@example.test")
                        .param("phoneNumber", "+1-555-0100"))
                .andExpect(status().is3xxRedirection()).andReturn();
        long id = customerRepository.findAll().get(0).getId();
        assertEquals("/customers/" + id, postResult.getResponse().getRedirectedUrl());
        Customer saved = customerRepository.findById(id).orElseThrow();
        assertEquals(CustomerStatus.ACTIVE, saved.getStatus());
        assertNotNull(saved.getCreatedAt());
        assertNotNull(saved.getUpdatedAt());

        mockMvc.perform(get("/customers/" + id)).andExpect(status().isOk())
                .andExpect(view().name("customers/details"))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("middleName", org.hamcrest.Matchers.is("Taylor"))))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("address", org.hamcrest.Matchers.is("42 Example Street"))))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("status", org.hamcrest.Matchers.is(CustomerStatus.ACTIVE))))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("createdAt", org.hamcrest.Matchers.notNullValue())))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("updatedAt", org.hamcrest.Matchers.notNullValue())));
    }

    @Test
    void invalidRegistrationRendersFieldFeedbackWithoutPersisting() throws Exception {
        mockMvc.perform(post("/customers").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("firstName", " ").param("lastName", "Morgan").param("email", "invalid"))
                .andExpect(status().isOk()).andExpect(view().name("customers/new"))
                .andExpect(model().attributeHasFieldErrors("customerForm", "firstName", "email"));
        assertEquals(0, customerRepository.count());
    }

    @Test
    void editShowsStatusAndUpdateCanChangeIt() throws Exception {
        long id = registerCustomer();
        Customer saved = customerRepository.findById(id).orElseThrow();
        mockMvc.perform(get("/customers/" + id + "/edit")).andExpect(status().isOk())
                .andExpect(view().name("customers/edit"))
                .andExpect(model().attribute("customerId", id))
                .andExpect(model().attribute("customerForm", org.hamcrest.Matchers.hasProperty("status", org.hamcrest.Matchers.is(CustomerStatus.ACTIVE))))
                .andExpect(model().attribute("customerForm", org.hamcrest.Matchers.hasProperty("version", org.hamcrest.Matchers.is(saved.getVersion()))));

        mockMvc.perform(post("/customers/" + id).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("firstName", "Alex").param("lastName", "Morgan")
                        .param("status", "INACTIVE").param("version", "0"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/customers/" + id));
        assertEquals(CustomerStatus.INACTIVE, customerRepository.findById(id).orElseThrow().getStatus());
    }

    @Test
    void staleEditShowsConflictAndKeepsCurrentDatabaseValues() throws Exception {
        long id = registerCustomer();
        Customer current = customerRepository.findById(id).orElseThrow();
        current.setFirstName("Winner");
        customerRepository.saveAndFlush(current);

        mockMvc.perform(post("/customers/" + id).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("firstName", "Loser").param("lastName", "Morgan")
                        .param("status", "ACTIVE").param("version", "0"))
                .andExpect(status().isOk()).andExpect(view().name("customers/edit"))
                .andExpect(model().attribute("conflict", true))
                .andExpect(model().attribute("customer", org.hamcrest.Matchers.hasProperty("firstName", org.hamcrest.Matchers.is("Winner"))));
        assertEquals("Winner", customerRepository.findById(id).orElseThrow().getFirstName());
        assertEquals(1L, customerRepository.findById(id).orElseThrow().getVersion());
    }

    private long registerCustomer() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        return created.get("id").asLong();
    }
}
