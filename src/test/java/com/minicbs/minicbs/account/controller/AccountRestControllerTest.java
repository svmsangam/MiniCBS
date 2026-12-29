package com.minicbs.minicbs.account.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.account.service.AccountService;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AccountRestControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private AccountService accountService;

    @MockitoSpyBean private LedgerAccountRepository ledgerAccountRepositorySpy;

    private final List<Long> createdAccountIds = new ArrayList<>();
    private Long customerId;

    @BeforeEach
    void createActiveCustomer() {
        Customer customer = new Customer();
        customer.setFirstName("Account");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(Instant.now());
        customer.setUpdatedAt(customer.getCreatedAt());
        customerId = customerRepository.saveAndFlush(customer).getId();
    }

    @AfterEach
    void removeTestRecords() {
        createdAccountIds.forEach(accountId ->
                ledgerAccountRepository.findByAccountId(accountId)
                        .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId())));
        createdAccountIds.forEach(accountRepository::deleteById);
        createdAccountIds.clear();
        if (customerId != null) {
            customerRepository.deleteById(customerId);
        }
    }

    @Test
    void createReturnsCreatedLocationAndServerManagedAccountFields() throws Exception {
        var result = mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest("SAVINGS")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.accountNumber").value(org.hamcrest.Matchers.startsWith("ACC")))
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.type").value("SAVINGS"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.balance").value(0.00))
                .andExpect(jsonPath("$.openedAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Long accountId = body.get("id").asLong();
        createdAccountIds.add(accountId);
        assertEquals("/api/accounts/" + accountId, result.getResponse().getHeader("Location"));
        assertNotNull(body.get("accountNumber").asText());
    }

    @Test
    void successfulCreationCreatesExactlyOneCustomerLedgerMapping() throws Exception {
        Long accountId = createAccount("SAVINGS");

        var mappings = ledgerAccountRepository.findAll().stream()
                .filter(mapping -> mapping.getAccount() != null
                        && mapping.getAccount().getId().equals(accountId))
                .toList();

        assertEquals(1, mappings.size());
        assertEquals("CUSTOMER-" + accountId, mappings.get(0).getCode());
        assertEquals(com.minicbs.minicbs.account.entity.LedgerAccountType.CUSTOMER,
                mappings.get(0).getAccountType());
        assertEquals(accountId, mappings.get(0).getAccount().getId());
    }

    @Test
    void ledgerPersistenceFailureRollsBackAccountAndLedgerRecords() {
        long accountCountBefore = accountRepository.count();
        long customerMappingCountBefore = ledgerAccountRepository.findAll().stream()
                .filter(mapping -> mapping.getAccount() != null)
                .count();

        doThrow(new DataIntegrityViolationException("forced ledger persistence failure"))
                .when(ledgerAccountRepositorySpy)
                .saveAndFlush(any(LedgerAccount.class));

        assertThrows(DataIntegrityViolationException.class,
                () -> accountService.create(customerId, com.minicbs.minicbs.account.entity.AccountType.SAVINGS));

        assertEquals(accountCountBefore, accountRepository.count());
        assertEquals(customerMappingCountBefore,
                ledgerAccountRepository.findAll().stream()
                        .filter(mapping -> mapping.getAccount() != null)
                        .count());
    }

    @Test
    void retrieveAccountAndBalanceReturnsInitialZeroBalance() throws Exception {
        Long accountId = createAccount("CURRENT");

        mockMvc.perform(get("/api/accounts/" + accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(accountId))
                .andExpect(jsonPath("$.type").value("CURRENT"))
                .andExpect(jsonPath("$.balance").value(0.00));
        mockMvc.perform(get("/api/accounts/" + accountId + "/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(accountId))
                .andExpect(jsonPath("$.balance").value(0.00));
    }

    @Test
    void savingsAndCurrentAccountsReceiveDistinctServerGeneratedNumbers() throws Exception {
        Long savingsId = createAccount("SAVINGS");
        Long currentId = createAccount("CURRENT");

        Account savings = accountRepository.findById(savingsId).orElseThrow();
        Account current = accountRepository.findById(currentId).orElseThrow();
        assertNotEquals(savings.getAccountNumber(), current.getAccountNumber());
        assertEquals(customerId, savings.getCustomer().getId());
        assertEquals(customerId, current.getCustomer().getId());
    }

    @Test
    void missingCustomerAndAccountReturnNotFound() throws Exception {
        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":999999999,\"type\":\"SAVINGS\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/accounts/999999999"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/accounts/999999999/balance"))
                .andExpect(status().isNotFound());
    }

    @Test
    void inactiveCustomerCannotOpenAccountButExistingAccountRemainsVisible() throws Exception {
        Long accountId = createAccount("SAVINGS");
        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.setStatus(CustomerStatus.INACTIVE);
        customerRepository.saveAndFlush(customer);

        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest("CURRENT")))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/accounts/" + accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void invalidAndClientManagedCreateFieldsReturnBadRequest() throws Exception {
        long accountCountBefore = accountRepository.count();
        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":0,\"type\":\"SAVINGS\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SAVINGS\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + customerId + ",\"type\":\"UNSUPPORTED\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\"}"))
                .andExpect(status().isBadRequest());

        for (String property : new String[]{"accountNumber", "status", "balance", "openedAt", "updatedAt", "version", "currency"}) {
            String body = "{\"customerId\":" + customerId + ",\"type\":\"SAVINGS\",\"" + property + "\":\"value\"}";
            mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(accountCountBefore, accountRepository.count());
    }

    @Test
    void statusUpdateRequiresCurrentVersionAndPreservesBalance() throws Exception {
        Long accountId = createAccount("SAVINGS");

        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.balance").value(0.00));
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"version\":0}"))
                .andExpect(status().isConflict());
    }

    @Test
    void suspendedAccountCanBeReactivatedWhileCustomerIsActive() throws Exception {
        Long accountId = createAccount("SAVINGS");
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.balance").value(0.00));
    }

    @Test
    void suspendedAccountCannotBeActivatedWhileCustomerIsInactive() throws Exception {
        Long accountId = createAccount("SAVINGS");
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.setStatus(CustomerStatus.INACTIVE);
        customerRepository.saveAndFlush(customer);

        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"version\":1}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/accounts/" + accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void unsupportedStatusAndExtraStatusFieldsReturnBadRequest() throws Exception {
        Long accountId = createAccount("CURRENT");
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\",\"version\":0}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"version\":0,\"balance\":999}"))
                .andExpect(status().isBadRequest());
    }

    private Long createAccount(String type) throws Exception {
        var result = mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest(type)))
                .andExpect(status().isCreated()).andReturn();
        Long accountId = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        createdAccountIds.add(accountId);
        return accountId;
    }

    private String createRequest(String type) {
        return "{\"customerId\":" + customerId + ",\"type\":\"" + type + "\"}";
    }
}
