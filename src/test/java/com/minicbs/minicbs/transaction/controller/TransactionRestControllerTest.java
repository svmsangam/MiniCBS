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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

        LedgerAccount customerLedger = new LedgerAccount();
        customerLedger.setAccount(account);
        customerLedger.setCode("CUSTOMER-" + account.getId());
        customerLedger.setAccountType(LedgerAccountType.CUSTOMER);
        ledgerAccountRepository.saveAndFlush(customerLedger);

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
        for (Long transactionId : createdTransactionIds) {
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
        assertTrue(transactionRepository.findById(transactionId).isPresent());
        assertDepositPosting(transactionId);
    }

    @Test
    void withdrawalReturnsCreatedLocationAndPersistsBalanceTransactionAndLedger() throws Exception {
        var result = mockMvc.perform(post("/api/transactions/withdrawals")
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
        assertWithdrawalPosting(transactionId);
    }

    @Test
    void requestValidationFailuresReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/transactions/deposits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":0,\"amount\":10.00}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + "}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/deposits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":0.00}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":1.001}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transactions/deposits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":100000000000000000.00}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownAccountReturnsNotFound() throws Exception {
        mockMvc.perform(post("/api/transactions/deposits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":999999999,\"amount\":10.00}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void suspendedWithdrawalReturnsConflict() throws Exception {
        account.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(account);

        mockMvc.perform(post("/api/transactions/withdrawals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isConflict());
    }

    @Test
    void insufficientFundsReturnsConflictWithoutChanges() throws Exception {
        account.setBalance(new BigDecimal("10.00"));
        accountRepository.saveAndFlush(account);

        mockMvc.perform(post("/api/transactions/withdrawals")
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
        String keyPrefix = "TRANSFER-INTERNAL-" + destinationAccount.getId() + "-";
        assertEquals(keyPrefix, persisted.getIdempotencyKey().substring(0, keyPrefix.length()));
        java.util.UUID.fromString(persisted.getIdempotencyKey().substring(keyPrefix.length()));

        assertTransferPosting(transactionId, destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));
    }

    @Test
    void sameAccountTransferReturnsBadRequestWithoutChanges() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        mockMvc.perform(post("/api/transactions/transfers")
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
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceAccountId\":999999999,\"destinationAccountId\":"
                                + destinationAccount.getId() + ",\"amount\":10.00}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/transactions/transfers")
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
