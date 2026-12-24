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
import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
class FinancialTransactionRollbackIntegrationTest {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private FinancialTransactionService transactionService;
    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean private FinancialTransactionRepository transactionRepositorySpy;
    @MockitoSpyBean private LedgerEntryRepository ledgerEntryRepositorySpy;
    @MockitoSpyBean private AccountRepository accountRepositorySpy;

    private Customer customer;
    private Account account;

    @BeforeEach
    void createCustomerAccountAndLedgerMapping() {
        Instant now = Instant.now();
        customer = new Customer();
        customer.setFirstName("Rollback");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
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
            String accountKeyPrefix = "%-INTERNAL-" + account.getId() + "-%";
            jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id IN "
                    + "(SELECT id FROM financial_transactions WHERE idempotency_key LIKE ?)", accountKeyPrefix);
            jdbcTemplate.update("DELETE FROM financial_transactions WHERE idempotency_key LIKE ?", accountKeyPrefix);
        }

        if (account != null) {
            ledgerAccountRepository.findByAccountId(account.getId())
                    .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
            accountRepository.deleteById(account.getId());
        }
        if (customer != null) customerRepository.deleteById(customer.getId());
    }

    @Test
    void depositRollsBackWhenTransactionPersistenceFails() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced transaction persistence failure"))
                .when(transactionRepositorySpy).saveAndFlush(any(FinancialTransaction.class));

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenTransactionPersistenceFails() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced transaction persistence failure"))
                .when(transactionRepositorySpy).saveAndFlush(any(FinancialTransaction.class));

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void depositRollsBackWhenLedgerEntryPersistenceFailsAfterTransactionSave() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced ledger persistence failure"))
                .when(ledgerEntryRepositorySpy).saveAllAndFlush(any());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenLedgerEntryPersistenceFailsAfterTransactionSave() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced ledger persistence failure"))
                .when(ledgerEntryRepositorySpy).saveAllAndFlush(any());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void depositRollsBackWhenAccountBalancePersistenceFailsAfterLedgerWrites() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced account persistence failure"))
                .when(accountRepositorySpy).saveAndFlush(any(Account.class));

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenAccountBalancePersistenceFailsAfterLedgerWrites() {
        Baseline baseline = captureBaseline();

        doThrow(new DataIntegrityViolationException("forced account persistence failure"))
                .when(accountRepositorySpy).saveAndFlush(any(Account.class));

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw(account.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    private Baseline captureBaseline() {
        return new Baseline(
                accountRepository.findById(account.getId()).orElseThrow().getBalance(),
                transactionRepository.count(),
                ledgerEntryRepository.count(),
                ledgerAccountRepository.count());
    }

    private void assertUnchanged(Baseline baseline) {
        assertEquals(baseline.balance(),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(baseline.transactionCount(), transactionRepository.count());
        assertEquals(baseline.ledgerEntryCount(), ledgerEntryRepository.count());
        assertEquals(baseline.ledgerAccountCount(), ledgerAccountRepository.count());
    }

    private void assertClearingLedgerIntact() {
        LedgerAccount clearing = ledgerAccountRepository.findByCode("CASH_CLEARING").orElseThrow();
        assertEquals(LedgerAccountType.CASH_CLEARING, clearing.getAccountType());
        assertNull(clearing.getAccount());
    }

    private record Baseline(BigDecimal balance, long transactionCount,
                            long ledgerEntryCount, long ledgerAccountCount) {
    }
}
