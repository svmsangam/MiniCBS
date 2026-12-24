package com.minicbs.minicbs.transaction.service;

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
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.entity.LedgerEntry;
import com.minicbs.minicbs.transaction.entity.LedgerEntryDirection;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
class FinancialTransactionServiceIntegrationTest {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private FinancialTransactionService transactionService;

    @MockitoSpyBean private LedgerEntryRepository ledgerEntryRepositorySpy;

    private Customer customer;
    private Account account;

    @BeforeEach
    void createCustomerAndAccount() {
        customer = new Customer();
        customer.setFirstName("Transaction");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        Instant now = Instant.now();
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        customer = customerRepository.saveAndFlush(customer);

        account = new Account();
        account.setAccountNumber("ACC" + String.format("%012d", System.nanoTime()));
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
    }

    @AfterEach
    void removeTestRecords() {
        if (account != null) {
            jdbcTemplate.update("DELETE FROM ledger_entries");
            jdbcTemplate.update("DELETE FROM financial_transactions");
            ledgerAccountRepository.findByAccountId(account.getId())
                    .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
            accountRepository.deleteById(account.getId());
        }
        if (customer != null) customerRepository.deleteById(customer.getId());
    }

    @Test
    void depositActiveAccountUpdatesBalanceAndCreatesBalancedEntries() {
        FinancialTransactionResponse response = transactionService.deposit(account.getId(), new BigDecimal("25.50"));

        Account loaded = accountRepository.findById(account.getId()).orElseThrow();
        assertEquals(new BigDecimal("125.50"), loaded.getBalance());
        assertBalanced(response.getId());
    }

    @Test
    void depositSuspendedAccountUpdatesBalanceAndCreatesBalancedEntries() {
        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);

        FinancialTransactionResponse response = transactionService.deposit(account.getId(), new BigDecimal("25.50"));

        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertBalanced(response.getId());
    }

    @Test
    void withdrawalActiveAccountUpdatesBalanceAndCreatesBalancedEntries() {
        FinancialTransactionResponse response = transactionService.withdraw(account.getId(), new BigDecimal("25.50"));

        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertBalanced(response.getId());
    }

    @Test
    void withdrawalSuspendedAndInsufficientFundsLeaveNoFinancialChanges() {
        long transactionCount = transactionRepository.count();

        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.withdraw(account.getId(), new BigDecimal("25.00")));

        account.setStatus(AccountStatus.ACTIVE);
        account.setBalance(new BigDecimal("10.00"));
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.withdraw(account.getId(), new BigDecimal("25.00")));

        assertEquals(new BigDecimal("10.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCount, transactionRepository.count());
    }

    @Test
    void invalidAmountsLeaveNoFinancialChanges() {
        long transactionCount = transactionRepository.count();
        for (BigDecimal amount : java.util.Arrays.asList(null, BigDecimal.ZERO,
                new BigDecimal("-1.00"), new BigDecimal("1.001"),
                new BigDecimal("100000000000000000.00"))) {
            assertThrows(TransactionValidationException.class,
                    () -> transactionService.deposit(account.getId(), amount));
        }
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCount, transactionRepository.count());
    }

    @Test
    void ledgerPersistenceFailureRollsBackBalanceTransactionAndEntries() {
        long balanceBefore = 100;
        long transactionCountBefore = transactionRepository.count();

        doThrow(new DataIntegrityViolationException("forced ledger persistence failure"))
                .when(ledgerEntryRepositorySpy)
                .saveAllAndFlush(any());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit(account.getId(), new BigDecimal("25.00")));

        assertEquals(BigDecimal.valueOf(balanceBefore).setScale(2),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(0, ledgerEntryRepository.count());
    }

    private void assertBalanced(Long transactionId) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());
        BigDecimal debits = entries.stream()
                .filter(entry -> entry.getDirection() == LedgerEntryDirection.DEBIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = entries.stream()
                .filter(entry -> entry.getDirection() == LedgerEntryDirection.CREDIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(debits, credits);
    }
}
