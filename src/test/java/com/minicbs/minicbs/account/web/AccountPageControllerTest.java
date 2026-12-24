package com.minicbs.minicbs.account.web;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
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
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
class AccountPageControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private AccountService accountService;

    private final List<Long> testAccountIds = new ArrayList<>();
    private Long customerId;

    @BeforeEach
    void createActiveCustomer() {
        Customer customer = new Customer();
        customer.setFirstName("Page");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(Instant.now());
        customer.setUpdatedAt(customer.getCreatedAt());
        customerId = customerRepository.saveAndFlush(customer).getId();
    }

    @AfterEach
    void removeTestRecords() {
        testAccountIds.forEach(accountId ->
                ledgerAccountRepository.findByAccountId(accountId)
                        .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId())));
        testAccountIds.forEach(accountRepository::deleteById);
        testAccountIds.clear();
        if (customerId != null) customerRepository.deleteById(customerId);
    }

    @Test
    void creationPageProvidesAccountTypesAndUsesJspView() throws Exception {
        mockMvc.perform(get("/accounts/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/new"))
                .andExpect(model().attributeExists("accountForm", "accountTypes"));

        String page = Files.readString(Path.of("src/main/webapp/WEB-INF/jsp/accounts/new.jsp"));
        assertTrue(page.contains("path=\"customerId\""));
        assertTrue(page.contains("path=\"type\""));
        assertFalse(page.contains("path=\"currency\""));

        String homePage = Files.readString(Path.of("src/main/webapp/WEB-INF/jsp/home.jsp"));
        String detailsPage = Files.readString(Path.of("src/main/webapp/WEB-INF/jsp/accounts/details.jsp"));
        assertTrue(homePage.contains("<c:url var=\"newAccountUrl\" value=\"/accounts/new\" />"));
        assertTrue(detailsPage.contains("<c:url var=\"newAccountUrl\" value=\"/accounts/new\" />"));
        assertFalse(homePage.contains("href=\"/accounts/new\""));
        assertFalse(detailsPage.contains("href=\"/accounts/new\""));
    }

    @Test
    void validFormCreatesAccountAndRedirectsToDetails() throws Exception {
        var result = mockMvc.perform(post("/accounts").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customerId", customerId.toString()).param("type", "CURRENT"))
                .andExpect(status().is3xxRedirection()).andReturn();

        Long accountId = accountRepository.findAll().stream()
                .filter(account -> account.getCustomer().getId().equals(customerId))
                .findFirst().orElseThrow().getId();
        testAccountIds.add(accountId);
        assertEquals("/accounts/" + accountId, result.getResponse().getRedirectedUrl());
        Account account = accountRepository.findById(accountId).orElseThrow();
        assertEquals(AccountType.CURRENT, account.getType());
        assertEquals(AccountStatus.ACTIVE, account.getStatus());
        assertEquals(0, account.getBalance().compareTo(java.math.BigDecimal.ZERO));
    }

    @Test
    void invalidFormShowsFieldErrorsWithoutCreatingAccount() throws Exception {
        mockMvc.perform(post("/accounts").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customerId", "0").param("type", "INVALID"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/new"))
                .andExpect(model().attributeHasFieldErrors("accountForm", "customerId", "type"));
        assertEquals(0, accountRepository.count());
    }

    @Test
    void inactiveAndUnknownCustomerShowCreationFeedback() throws Exception {
        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.setStatus(CustomerStatus.INACTIVE);
        customerRepository.saveAndFlush(customer);

        mockMvc.perform(post("/accounts").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customerId", customerId.toString()).param("type", "SAVINGS"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/new"))
                .andExpect(model().attributeExists("formError"));
        mockMvc.perform(post("/accounts").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customerId", "999999999").param("type", "SAVINGS"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/new"))
                .andExpect(model().attributeExists("formError"));
        assertEquals(0, accountRepository.count());
    }

    @Test
    void detailsShowsAccountAndStatusFormCanSuspendIt() throws Exception {
        Long accountId = createAccount();
        mockMvc.perform(get("/accounts/" + accountId))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/details"))
                .andExpect(model().attribute("account", org.hamcrest.Matchers.hasProperty("type", org.hamcrest.Matchers.is(AccountType.SAVINGS))))
                .andExpect(model().attribute("statusForm", org.hamcrest.Matchers.hasProperty("version", org.hamcrest.Matchers.is(0L))));

        mockMvc.perform(post("/accounts/" + accountId + "/status").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("status", "SUSPENDED").param("version", "0"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/accounts/" + accountId));
        assertEquals(AccountStatus.SUSPENDED, accountRepository.findById(accountId).orElseThrow().getStatus());
    }

    @Test
    void staleStatusFormShowsConflictAndCurrentAccount() throws Exception {
        Long accountId = createAccount();
        Account account = accountRepository.findById(accountId).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(account);

        mockMvc.perform(post("/accounts/" + accountId + "/status").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("status", "ACTIVE").param("version", "0"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/details"))
                .andExpect(model().attribute("conflict", true))
                .andExpect(model().attribute("account", org.hamcrest.Matchers.hasProperty("status", org.hamcrest.Matchers.is(AccountStatus.SUSPENDED))));
        assertEquals(AccountStatus.SUSPENDED, accountRepository.findById(accountId).orElseThrow().getStatus());
    }

    @Test
    void activationForInactiveCustomerShowsConflictAndPreservesSuspension() throws Exception {
        Long accountId = createAccount();
        Account account = accountRepository.findById(accountId).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(account);
        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.setStatus(CustomerStatus.INACTIVE);
        customerRepository.saveAndFlush(customer);

        mockMvc.perform(post("/accounts/" + accountId + "/status").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("status", "ACTIVE").param("version", "1"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/details"))
                .andExpect(model().attribute("conflict", true))
                .andExpect(model().attributeExists("statusError"));
        assertEquals(AccountStatus.SUSPENDED, accountRepository.findById(accountId).orElseThrow().getStatus());
    }

    private Long createAccount() {
        Long accountId = accountService.create(customerId, AccountType.SAVINGS).getId();
        testAccountIds.add(accountId);
        return accountId;
    }
}
