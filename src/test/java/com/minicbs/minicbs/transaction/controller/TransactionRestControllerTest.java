package com.minicbs.minicbs.transaction.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.entity.LedgerEntry;
import com.minicbs.minicbs.transaction.entity.LedgerEntryDirection;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TransactionRestControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Customer customer;
    private Account account;
    private Account destinationAccount;
    private LedgerAccount customerLedger;
    private final List<Long> createdTransactionIds = new ArrayList<>();

    @BeforeEach
    void createCustomerAccountAndLedgerMapping() {
        Instant now = Instant.now();
        customer = new Customer();
        customer.setFirstName("Transaction");
        customer.setLastName("RestTest");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        customer = customerRepository.saveAndFlush(customer);

        long accountSequence = System.nanoTime();
        account = new Account();
        account.setAccountNumber("ACC" + String.format("%012d", accountSequence));
        account.setCustomer(customer);
        account.setType(AccountType.SAVINGS);
        account.setStatus(AccountStatus.ACTIVE);
        account.setBalance(new BigDecimal("100.00"));
        account.setOpenedAt(now);
        account.setUpdatedAt(now);
        account = accountRepository.saveAndFlush(account);

        customerLedger = new LedgerAccount();
        customerLedger.setAccount(account);
        customerLedger.setCode("CUSTOMER-" + account.getId());
        customerLedger.setAccountType(LedgerAccountType.CUSTOMER);
        customerLedger = ledgerAccountRepository.saveAndFlush(customerLedger);

        destinationAccount = new Account();
        destinationAccount.setAccountNumber("ACC" + String.format("%012d", accountSequence + 1));
        destinationAccount.setCustomer(customer);
        destinationAccount.setType(AccountType.SAVINGS);
        destinationAccount.setStatus(AccountStatus.ACTIVE);
        destinationAccount.setBalance(new BigDecimal("100.00"));
        destinationAccount.setOpenedAt(now);
        destinationAccount.setUpdatedAt(now);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);

        LedgerAccount destinationLedger = new LedgerAccount();
        destinationLedger.setAccount(destinationAccount);
        destinationLedger.setCode("CUSTOMER-" + destinationAccount.getId());
        destinationLedger.setAccountType(LedgerAccountType.CUSTOMER);
        ledgerAccountRepository.saveAndFlush(destinationLedger);
    }

    @AfterEach
    void removeTestRecords() {
        for (Long transactionId : createdTransactionIds.stream()
                .sorted(Comparator.reverseOrder()).toList()) {
            jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id = ?", transactionId);
            jdbcTemplate.update("DELETE FROM financial_transactions WHERE id = ?", transactionId);
        }
        createdTransactionIds.clear();

        deleteAccountAndLedgerMapping(account);
        deleteAccountAndLedgerMapping(destinationAccount);
        if (customer != null) customerRepository.deleteById(customer.getId());
    }

    private void deleteAccountAndLedgerMapping(Account accountToDelete) {
        if (accountToDelete == null) {
            return;
        }
        ledgerAccountRepository.findByAccountId(accountToDelete.getId())
                .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
        accountRepository.deleteById(accountToDelete.getId());
    }

    @Test
    void depositReturnsCreatedLocationAndPersistsBalanceTransactionAndLedger() throws Exception {
        var result = mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "rest-deposit-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":25.50}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Long transactionId = body.get("id").asLong();
        createdTransactionIds.add(transactionId);
        assertEquals("/api/transactions/" + transactionId,
                result.getResponse().getHeader("Location"));

        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        FinancialTransaction persisted = transactionRepository.findById(transactionId).orElseThrow();
        assertEquals("rest-deposit-key", persisted.getIdempotencyKey());
        assertEquals("DEPOSIT:" + account.getId() + ":25.50", persisted.getRequestFingerprint());
        assertDepositPosting(transactionId);
    }

    @Test
    void withdrawalReturnsCreatedLocationAndPersistsBalanceTransactionAndLedger() throws Exception {
        var result = mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "rest-withdrawal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":25.50}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Long transactionId = body.get("id").asLong();
        createdTransactionIds.add(transactionId);
        assertEquals("/api/transactions/" + transactionId,
                result.getResponse().getHeader("Location"));

        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        FinancialTransaction persisted = transactionRepository.findById(transactionId).orElseThrow();
        assertEquals("rest-withdrawal-key", persisted.getIdempotencyKey());
        assertEquals("WITHDRAWAL:" + account.getId() + ":25.50", persisted.getRequestFingerprint());
        assertWithdrawalPosting(transactionId);
    }

    @Test
    void requestValidationFailuresReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "validation-deposit-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":0,\"amount\":10.00}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "validation-withdrawal-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + "}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "validation-deposit-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":0.00}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "validation-withdrawal-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":1.001}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "validation-deposit-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":100000000000000000.00}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownAccountReturnsNotFound() throws Exception {
        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "unknown-account-deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":999999999,\"amount\":10.00}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void suspendedWithdrawalReturnsConflict() throws Exception {
        account.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(account);

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "suspended-withdrawal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isConflict());
    }

    @Test
    void insufficientFundsReturnsConflictWithoutChanges() throws Exception {
        account.setBalance(new BigDecimal("10.00"));
        accountRepository.saveAndFlush(account);

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "insufficient-funds-withdrawal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":25.00}"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("10.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
    }

    @Test
    void depositBalanceOverflowReturnsConflictWithoutChanges() throws Exception {
        account.setBalance(new BigDecimal("99999999999999999.98"));
        accountRepository.saveAndFlush(account);
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "overflow-deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":0.02}"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("99999999999999999.98"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void transferReturnsCreatedLocationAndPersistsBalancesTransactionAndLedger() throws Exception {
        var result = mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "rest-transfer-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + destinationAccount.getId()
                                + ",\"destinationAccountId\":" + account.getId()
                                + ",\"amount\":25.50}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Long transactionId = body.get("id").asLong();
        createdTransactionIds.add(transactionId);
        assertEquals("/api/transactions/" + transactionId,
                result.getResponse().getHeader("Location"));

        assertEquals(new BigDecimal("125.50"), balanceOf(account));
        assertEquals(new BigDecimal("74.50"), balanceOf(destinationAccount));

        FinancialTransaction persisted = transactionRepository.findById(transactionId).orElseThrow();
        assertEquals(TransactionType.TRANSFER, persisted.getType());
        assertEquals(TransactionStatus.COMPLETED, persisted.getStatus());
        assertEquals(new BigDecimal("25.50"), persisted.getAmount());
        assertEquals("TRANSFER:" + destinationAccount.getId() + ":" + account.getId() + ":25.50",
                persisted.getRequestFingerprint());
        assertEquals("rest-transfer-key", persisted.getIdempotencyKey());

        assertTransferPosting(transactionId, destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));
    }

    @Test
    void sameAccountTransferReturnsBadRequestWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "same-account-transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + account.getId()
                                + ",\"amount\":10.00}"))
                .andExpect(status().isBadRequest());

        assertBalancesUnchanged();
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void transferValidationFailuresReturnBadRequestWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        String sourceId = account.getId().toString();
        String destinationId = destinationAccount.getId().toString();

        String[] invalidBodies = {
                "{\"destinationAccountId\":" + destinationId + ",\"amount\":10.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"amount\":10.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId + "}",
                "{\"sourceAccountId\":0,\"destinationAccountId\":" + destinationId + ",\"amount\":10.00}",
                "{\"sourceAccountId\":-1,\"destinationAccountId\":" + destinationId + ",\"amount\":10.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":0,\"amount\":10.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":-1,\"amount\":10.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId + ",\"amount\":0.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId + ",\"amount\":-1.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId + ",\"amount\":1.001}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId
                        + ",\"amount\":100000000000000000.00}",
                "{\"sourceAccountId\":" + sourceId + ",\"destinationAccountId\":" + destinationId
                        + ",\"amount\":10.00,\"currency\":\"USD\"}"
        };
        for (String body : invalidBodies) {
            mockMvc.perform(post("/api/transactions/transfers")
                            .header("Idempotency-Key", "invalid-transfer-body")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        assertBalancesUnchanged();
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void unknownTransferAccountsReturnNotFoundWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "unknown-transfer-source")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":999999999,\"destinationAccountId\":"
                                + destinationAccount.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "unknown-transfer-destination")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":999999999,\"amount\":10.00}"))
                .andExpect(status().isNotFound());

        assertBalancesUnchanged();
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void suspendedTransferAccountsReturnConflictWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);
        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "suspended-transfer-source")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":10.00}"))
                .andExpect(status().isConflict());
        account.setStatus(AccountStatus.ACTIVE);
        account = accountRepository.saveAndFlush(account);

        destinationAccount.setStatus(AccountStatus.SUSPENDED);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);
        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "suspended-transfer-destination")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":10.00}"))
                .andExpect(status().isConflict());
        destinationAccount.setStatus(AccountStatus.ACTIVE);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);

        assertBalancesUnchanged();
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void insufficientTransferFundsReturnConflictWithoutChanges() throws Exception {
        account.setBalance(new BigDecimal("10.00"));
        accountRepository.saveAndFlush(account);
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "insufficient-transfer-funds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":25.00}"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("10.00"), balanceOf(account));
        assertEquals(new BigDecimal("100.00"), balanceOf(destinationAccount));
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void transferDestinationOverflowReturnsConflictWithoutChanges() throws Exception {
        destinationAccount.setBalance(new BigDecimal("99999999999999999.98"));
        accountRepository.saveAndFlush(destinationAccount);
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "overflow-transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":0.02}"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("100.00"), balanceOf(account));
        assertEquals(new BigDecimal("99999999999999999.98"), balanceOf(destinationAccount));
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void missingOrMalformedIdempotencyKeyReturnsBadRequestWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        String depositBody = "{\"accountId\":" + account.getId() + ",\"amount\":10.00}";
        String withdrawalBody = "{\"accountId\":" + account.getId() + ",\"amount\":10.00}";
        String transferBody = "{\"sourceAccountId\":" + account.getId()
                + ",\"destinationAccountId\":" + destinationAccount.getId() + ",\"amount\":10.00}";

        mockMvc.perform(post("/api/transactions/deposits")
                        .contentType(MediaType.APPLICATION_JSON).content(depositBody))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/transactions/withdrawals")
                        .contentType(MediaType.APPLICATION_JSON).content(withdrawalBody))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/transactions/transfers")
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody))
                .andExpect(status().isBadRequest());

        for (String key : List.of("   ", "k".repeat(256))) {
            mockMvc.perform(post("/api/transactions/deposits")
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(depositBody))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(post("/api/transactions/withdrawals")
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(withdrawalBody))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(post("/api/transactions/transfers")
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(transferBody))
                    .andExpect(status().isBadRequest());
        }

        assertBalancesUnchanged();
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void reservedReversalPrefixCannotCollideWithInternalReversalIdempotencyKey() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits",
                "rest-reversal-prefix-source",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        createdTransactionIds.add(depositId);
        String internalReversalKey = "REVERSAL:" + depositId;
        long transactionCountAfterDeposit = transactionRepository.count();
        long ledgerEntryCountAfterDeposit = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", internalReversalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", internalReversalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", internalReversalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":10.00}"))
                .andExpect(status().isBadRequest());

        assertEquals(new BigDecimal("125.50"), balanceOf(account));
        assertEquals(transactionCountAfterDeposit, transactionRepository.count());
        assertEquals(ledgerEntryCountAfterDeposit, ledgerEntryRepository.count());

        var result = mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andReturn();

        Long reversalId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("id").asLong();
        createdTransactionIds.add(reversalId);
        assertEquals(internalReversalKey,
                transactionRepository.findById(reversalId).orElseThrow().getIdempotencyKey());
        assertEquals(new BigDecimal("100.00"), balanceOf(account));
    }

    @Test
    void identicalRetriesAcrossEndpointsReturnOriginalResultAndApplyEffectsOnce() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        String depositBody = "{\"accountId\":" + account.getId() + ",\"amount\":25.5}";
        String withdrawalBody = "{\"accountId\":" + account.getId() + ",\"amount\":10.00}";
        String transferBody = "{\"sourceAccountId\":" + account.getId()
                + ",\"destinationAccountId\":" + destinationAccount.getId() + ",\"amount\":5.0}";

        Long depositId = performTransaction("/api/transactions/deposits",
                "rest-retry-deposit", depositBody);
        Long depositRetryId = performTransaction("/api/transactions/deposits",
                "rest-retry-deposit", depositBody);
        Long withdrawalId = performTransaction("/api/transactions/withdrawals",
                "rest-retry-withdrawal", withdrawalBody);
        Long withdrawalRetryId = performTransaction("/api/transactions/withdrawals",
                "rest-retry-withdrawal", withdrawalBody);
        Long transferId = performTransaction("/api/transactions/transfers",
                "rest-retry-transfer", transferBody);
        Long transferRetryId = performTransaction("/api/transactions/transfers",
                "rest-retry-transfer", transferBody);
        createdTransactionIds.addAll(List.of(depositId, withdrawalId, transferId));

        assertEquals(depositId, depositRetryId);
        assertEquals(withdrawalId, withdrawalRetryId);
        assertEquals(transferId, transferRetryId);
        assertEquals(new BigDecimal("110.50"), balanceOf(account));
        assertEquals(new BigDecimal("105.00"), balanceOf(destinationAccount));
        assertEquals(transactionCountBefore + 3, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore + 6, ledgerEntryRepository.count());
        assertEquals("DEPOSIT:" + account.getId() + ":25.50",
                transactionRepository.findById(depositId).orElseThrow().getRequestFingerprint());
        assertEquals("WITHDRAWAL:" + account.getId() + ":10.00",
                transactionRepository.findById(withdrawalId).orElseThrow().getRequestFingerprint());
        assertEquals("TRANSFER:" + account.getId() + ":" + destinationAccount.getId() + ":5.00",
                transactionRepository.findById(transferId).orElseThrow().getRequestFingerprint());
    }

    @Test
    void reuseOfIdempotencyKeyAcrossOperationTypesReturnsConflictWithoutChanges() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "rest-shared-key",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.00}");
        createdTransactionIds.add(depositId);
        long transactionCountAfterDeposit = transactionRepository.count();
        long ledgerEntryCountAfterDeposit = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .header("Idempotency-Key", "rest-shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":25.00}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/transactions/transfers")
                        .header("Idempotency-Key", "rest-shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":" + account.getId()
                                + ",\"destinationAccountId\":" + destinationAccount.getId()
                                + ",\"amount\":25.00}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/transactions/deposits")
                        .header("Idempotency-Key", "rest-shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":24.00}"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("125.00"), balanceOf(account));
        assertEquals(new BigDecimal("100.00"), balanceOf(destinationAccount));
        assertEquals(transactionCountAfterDeposit, transactionRepository.count());
        assertEquals(ledgerEntryCountAfterDeposit, ledgerEntryRepository.count());
    }

    @Test
    void transactionDetailReturnsRecordedFieldsAndAffectedAccounts() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "detail-rest-deposit",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        Long transferId = performTransaction("/api/transactions/transfers", "detail-rest-transfer",
                "{\"sourceAccountId\":" + destinationAccount.getId()
                        + ",\"destinationAccountId\":" + account.getId() + ",\"amount\":5.00}");
        createdTransactionIds.addAll(List.of(depositId, transferId));

        var depositResult = mockMvc.perform(get("/api/transactions/" + depositId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(depositId))
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.affectedAccountIds[0]").value(account.getId()))
                .andExpect(jsonPath("$.affectedAccountIds.length()").value(1))
                .andReturn();
        assertEquals(depositId, objectMapper.readTree(
                depositResult.getResponse().getContentAsString()).get("id").asLong());

        Long lowerAccountId = Math.min(account.getId(), destinationAccount.getId());
        Long higherAccountId = Math.max(account.getId(), destinationAccount.getId());
        mockMvc.perform(get("/api/transactions/" + transferId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.affectedAccountIds[0]").value(lowerAccountId))
                .andExpect(jsonPath("$.affectedAccountIds[1]").value(higherAccountId))
                .andExpect(jsonPath("$.affectedAccountIds.length()").value(2));

        mockMvc.perform(get("/api/transactions/999999999"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/transactions/not-a-number"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void accountHistoryIncludesTransfersFromBothSidesAndExcludesUnrelatedAccounts() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "history-rest-deposit",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        Long transferId = performTransaction("/api/transactions/transfers", "history-rest-transfer",
                "{\"sourceAccountId\":" + account.getId() + ",\"destinationAccountId\":"
                        + destinationAccount.getId() + ",\"amount\":10.00}");
        createdTransactionIds.addAll(List.of(depositId, transferId));

        var accountResult = mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andReturn();
        JsonNode accountContent = objectMapper.readTree(
                accountResult.getResponse().getContentAsString()).get("content");
        assertEquals(List.of(transferId, depositId), contentIds(accountContent));

        mockMvc.perform(get("/api/accounts/" + destinationAccount.getId() + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(transferId))
                .andExpect(jsonPath("$.content[0].type").value("TRANSFER"))
                .andExpect(jsonPath("$.content[0].amount").value(10.00))
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].createdAt").exists())
                .andExpect(jsonPath("$.content[0].affectedAccountIds.length()").value(2));
    }

    @Test
    void accountHistoryDefaultsToTwentyItemsAndRejectsOutOfBoundsPagination() throws Exception {
        Instant sharedTimestamp = Instant.parse("2026-05-01T10:00:00Z");
        List<Long> syntheticIds = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            syntheticIds.add(createHistoryTransaction(customerLedger, "history-default-" + index,
                    TransactionType.DEPOSIT, new BigDecimal("1.00"), sharedTimestamp));
        }

        var defaultPage = mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andReturn();
        JsonNode defaultContent = objectMapper.readTree(
                defaultPage.getResponse().getContentAsString()).get("content");
        List<Long> expectedDefaultOrder = new ArrayList<>(syntheticIds.subList(5, 25));
        java.util.Collections.reverse(expectedDefaultOrder);
        assertEquals(expectedDefaultOrder, contentIds(defaultContent));
        assertEquals(account.getId(), defaultContent.get(0).get("affectedAccountIds").get(0).asLong());

        mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions")
                        .param("page", "1").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].id").value(syntheticIds.get(4)))
                .andExpect(jsonPath("$.content[4].id").value(syntheticIds.get(0)));

        mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions")
                        .param("page", "0").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content.length()").value(25));

        for (String query : List.of("size=101", "size=0", "page=-1", "page=abc", "size=abc")) {
            mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions?" + query))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/accounts/999999999/transactions"))
                .andExpect(status().isNotFound());
    }

    @Test
    void accountHistoryOrdersByCreatedAtDescendingBeforeIdDescending() throws Exception {
        Instant newerTimestamp = Instant.parse("2026-06-01T10:00:00Z");
        Instant olderTimestamp = newerTimestamp.minusSeconds(60);
        Long newerId = createHistoryTransaction(customerLedger, "history-order-newer",
                TransactionType.DEPOSIT, new BigDecimal("1.00"), newerTimestamp);
        Long olderHigherId = createHistoryTransaction(customerLedger, "history-order-older-a",
                TransactionType.DEPOSIT, new BigDecimal("1.00"), olderTimestamp);
        Long olderHighestId = createHistoryTransaction(customerLedger, "history-order-older-b",
                TransactionType.WITHDRAWAL, new BigDecimal("1.00"), olderTimestamp);

        var result = mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(3))
                .andReturn();

        JsonNode content = objectMapper.readTree(result.getResponse().getContentAsString()).get("content");
        assertEquals(List.of(newerId, olderHighestId, olderHigherId), contentIds(content));
    }

    @Test
    void reversalEndpointReturnsCreatedCompensatingTransactionAndPreservesHistory() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "rest-reversal-deposit",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        createdTransactionIds.add(depositId);

        var result = mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.affectedAccountIds[0]").value(account.getId()))
                .andExpect(jsonPath("$.affectedAccountIds.length()").value(1))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Long reversalId = body.get("id").asLong();
        createdTransactionIds.add(reversalId);
        assertEquals("/api/transactions/" + reversalId, result.getResponse().getHeader("Location"));
        assertEquals(new BigDecimal("100.00"), balanceOf(account));

        FinancialTransaction reversal = transactionRepository.findById(reversalId).orElseThrow();
        assertEquals(TransactionType.REVERSAL, reversal.getType());
        assertEquals(TransactionStatus.COMPLETED, reversal.getStatus());
        assertEquals(new BigDecimal("25.50"), reversal.getAmount());
        assertEquals(depositId, reversal.getReverses().getId());
        assertEquals("REVERSAL:" + depositId, reversal.getIdempotencyKey());
        assertEquals("REVERSAL:" + depositId, reversal.getRequestFingerprint());

        assertDepositPosting(depositId);
        assertLedgerEntry(reversalId, "CASH_CLEARING", "CREDIT", new BigDecimal("25.50"));
        assertLedgerEntry(reversalId, "CUSTOMER-" + account.getId(), "DEBIT", new BigDecimal("25.50"));
        assertEquals(2, ledgerEntryRepository.findAllByTransactionId(reversalId).size());

        mockMvc.perform(get("/api/accounts/" + account.getId() + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(reversalId))
                .andExpect(jsonPath("$.content[0].type").value("REVERSAL"))
                .andExpect(jsonPath("$.content[1].id").value(depositId))
                .andExpect(jsonPath("$.content[1].type").value("DEPOSIT"));
    }

    @Test
    void repeatedReversalReturnsConflictWithoutAdditionalChanges() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "rest-repeat-reversal-deposit",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        createdTransactionIds.add(depositId);
        var firstResult = mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isCreated())
                .andReturn();
        Long reversalId = objectMapper.readTree(firstResult.getResponse().getContentAsString())
                .get("id").asLong();
        createdTransactionIds.add(reversalId);
        long transactionCountAfterReversal = transactionRepository.count();
        long ledgerEntryCountAfterReversal = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("100.00"), balanceOf(account));
        assertEquals(transactionCountAfterReversal, transactionRepository.count());
        assertEquals(ledgerEntryCountAfterReversal, ledgerEntryRepository.count());
        assertDepositPosting(depositId);
    }

    @Test
    void reversalEndpointSupportsSuspendedAccountsWhenBalanceIsSufficient() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "rest-suspended-reversal",
                "{\"accountId\":" + account.getId() + ",\"amount\":25.50}");
        createdTransactionIds.add(depositId);
        Account suspendedAccount = accountRepository.findById(account.getId()).orElseThrow();
        suspendedAccount.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(suspendedAccount);

        var result = mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andReturn();

        Long reversalId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("id").asLong();
        createdTransactionIds.add(reversalId);
        assertEquals(new BigDecimal("100.00"), balanceOf(account));
        assertEquals(AccountStatus.SUSPENDED,
                accountRepository.findById(account.getId()).orElseThrow().getStatus());
    }

    @Test
    void reversalEndpointRejectsInsufficientFundsWithoutChanges() throws Exception {
        Long depositId = performTransaction("/api/transactions/deposits", "rest-insufficient-reversal-deposit",
                "{\"accountId\":" + account.getId() + ",\"amount\":50.00}");
        Long withdrawalId = performTransaction("/api/transactions/withdrawals",
                "rest-insufficient-reversal-withdrawal",
                "{\"accountId\":" + account.getId() + ",\"amount\":120.00}");
        createdTransactionIds.addAll(List.of(depositId, withdrawalId));
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/" + depositId + "/reversals"))
                .andExpect(status().isConflict());

        assertEquals(new BigDecimal("30.00"), balanceOf(account));
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void reversalEndpointRejectsUnknownTransactionAndInvalidIdentifier() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/999999999/reversals"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/transactions/not-a-number/reversals"))
                .andExpect(status().isBadRequest());

        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    private void assertLedgerEntry(Long transactionId, String ledgerCode,
                                   String direction, BigDecimal amount) {
        assertEquals(direction, jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, ledgerCode));
        assertEquals(amount, jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, ledgerCode));
    }

    private Long createHistoryTransaction(LedgerAccount ledgerAccount, String idempotencyKey,
                                          TransactionType type, BigDecimal amount, Instant createdAt) {
        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(type);
        transaction.setAmount(amount.setScale(2));
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setRequestFingerprint(type.name() + ":SYNTHETIC:" + idempotencyKey);
        transaction.setCreatedAt(createdAt);
        FinancialTransaction saved = transactionRepository.saveAndFlush(transaction);

        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(saved);
        entry.setLedgerAccount(ledgerAccount);
        entry.setAmount(amount.setScale(2));
        entry.setDirection(LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAndFlush(entry);
        createdTransactionIds.add(saved.getId());
        return saved.getId();
    }

    private List<Long> contentIds(JsonNode content) {
        List<Long> ids = new ArrayList<>();
        content.forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }

    private Long performTransaction(String path, String idempotencyKey, String body) throws Exception {
        var result = mockMvc.perform(post(path)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode responseBody = objectMapper.readTree(result.getResponse().getContentAsString());
        Long transactionId = responseBody.get("id").asLong();
        assertEquals(path.substring(0, path.lastIndexOf('/')) + "/" + transactionId,
                result.getResponse().getHeader("Location"));
        return transactionId;
    }

    private void assertBalancesUnchanged() {
        assertEquals(new BigDecimal("100.00"), balanceOf(account));
        assertEquals(new BigDecimal("100.00"), balanceOf(destinationAccount));
    }

    private BigDecimal balanceOf(Account accountToLoad) {
        return accountRepository.findById(accountToLoad.getId()).orElseThrow().getBalance();
    }

    private void assertTransferPosting(Long transactionId, Long sourceAccountId,
                                       Long destinationAccountId, BigDecimal amount) {
        assertEquals("DEBIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + sourceAccountId));
        assertEquals(amount, jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, "CUSTOMER-" + sourceAccountId));
        assertEquals("CREDIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + destinationAccountId));
        assertEquals(amount, jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, "CUSTOMER-" + destinationAccountId));
        Integer clearingEntries = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, Integer.class, transactionId);
        assertEquals(0, clearingEntries);
        assertEquals(2, ledgerEntryRepository.findAllByTransactionId(transactionId).size());
    }

    private void assertDepositPosting(Long transactionId) {
        assertEquals("DEBIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, String.class, transactionId));
        assertEquals("CREDIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + account.getId()));
        assertEquals(2, ledgerEntryRepository.findAllByTransactionId(transactionId).size());
    }

    private void assertWithdrawalPosting(Long transactionId) {
        assertEquals("DEBIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + account.getId()));
        assertEquals("CREDIT", jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, String.class, transactionId));
        assertEquals(2, ledgerEntryRepository.findAllByTransactionId(transactionId).size());
    }
}
