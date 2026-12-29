package com.minicbs.minicbs.transaction.repository;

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
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FinancialTransactionPersistenceTest {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Long customerId;
    private Long accountId;

    @Test
    void transactionAndLedgerAmountsUseNineteenDigitsAndTwoDecimalPlaces() {
        Integer transactionPrecision = jdbcTemplate.queryForObject("""
                SELECT numeric_precision FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'financial_transactions' AND column_name = 'amount'
                """, Integer.class);
        Integer transactionScale = jdbcTemplate.queryForObject("""
                SELECT numeric_scale FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'financial_transactions' AND column_name = 'amount'
                """, Integer.class);
        Integer entryPrecision = jdbcTemplate.queryForObject("""
                SELECT numeric_precision FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'ledger_entries' AND column_name = 'amount'
                """, Integer.class);
        Integer entryScale = jdbcTemplate.queryForObject("""
                SELECT numeric_scale FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'ledger_entries' AND column_name = 'amount'
                """, Integer.class);

        assertEquals(19, transactionPrecision);
        assertEquals(2, transactionScale);
        assertEquals(19, entryPrecision);
        assertEquals(2, entryScale);
    }

    @Test
    void persistsCompletedTransactionWithReversalAndLedgerRelationships() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount ledgerAccount = createLedgerAccount(account);

        FinancialTransaction original = createTransaction("idem-original", "deposit:1:100.00", null);
        FinancialTransaction reversal = createTransaction("idem-reversal", "reversal:1", original);

        LedgerEntry debit = new LedgerEntry();
        debit.setTransaction(original);
        debit.setLedgerAccount(ledgerAccount);
        debit.setAmount(new BigDecimal("100.00"));
        debit.setDirection(LedgerEntryDirection.DEBIT);

        LedgerEntry credit = new LedgerEntry();
        credit.setTransaction(original);
        credit.setLedgerAccount(ledgerAccount);
        credit.setAmount(new BigDecimal("100.00"));
        credit.setDirection(LedgerEntryDirection.CREDIT);

        ledgerEntryRepository.saveAllAndFlush(java.util.List.of(debit, credit));
        entityManager.clear();

        FinancialTransaction loaded = transactionRepository.findById(original.getId()).orElseThrow();
        assertEquals(TransactionType.DEPOSIT, loaded.getType());
        assertEquals(TransactionStatus.COMPLETED, loaded.getStatus());
        assertEquals(new BigDecimal("100.00"), loaded.getAmount());
        assertEquals("idem-original", loaded.getIdempotencyKey());

        var entries = ledgerEntryRepository.findAllByTransactionId(loaded.getId());
        assertEquals(2, entries.size());
        assertEquals(ledgerAccount.getId(), entries.get(0).getLedgerAccount().getId());
        assertEquals(ledgerAccount.getId(), entries.get(1).getLedgerAccount().getId());

        FinancialTransaction loadedReversal = transactionRepository.findById(reversal.getId()).orElseThrow();
        assertEquals(original.getId(), loadedReversal.getReverses().getId());
    }

    @Test
    void transactionAmountPersistsMaximumNumericBoundaryWithoutPrecisionLoss() {
        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(TransactionType.DEPOSIT);
        transaction.setAmount(new BigDecimal("99999999999999999.99"));
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey("max-transaction-amount");
        transaction.setRequestFingerprint("deposit:max");
        transaction.setCreatedAt(Instant.now());

        FinancialTransaction saved = transactionRepository.saveAndFlush(transaction);
        entityManager.clear();

        FinancialTransaction loaded = transactionRepository.findById(saved.getId()).orElseThrow();
        assertEquals(new BigDecimal("99999999999999999.99"), loaded.getAmount());
    }

    @Test
    void databaseRejectsTransactionAmountAboveNumericBoundary() {
        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(TransactionType.DEPOSIT);
        transaction.setAmount(new BigDecimal("100000000000000000.00"));
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey("over-max-transaction-amount");
        transaction.setRequestFingerprint("deposit:over-max");
        transaction.setCreatedAt(Instant.now());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionRepository.saveAndFlush(transaction));

    }

    @Test
    void databaseRejectsInvalidTransactionType() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO financial_transactions
                    (transaction_type, amount, status, idempotency_key, request_fingerprint, created_at)
                VALUES ('INVALID', 10.00, 'COMPLETED', 'bad-type', 'bad-type', ?)
                """, java.sql.Timestamp.from(Instant.now())));
    }

    @Test
    void databaseRejectsInvalidTransactionStatus() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO financial_transactions
                    (transaction_type, amount, status, idempotency_key, request_fingerprint, created_at)
                VALUES ('DEPOSIT', 10.00, 'FAILED', 'bad-status', 'bad-status', ?)
                """, java.sql.Timestamp.from(Instant.now())));
    }

    @Test
    void databaseRejectsNonPositiveTransactionAmount() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO financial_transactions
                    (transaction_type, amount, status, idempotency_key, request_fingerprint, created_at)
                VALUES ('DEPOSIT', 0.00, 'COMPLETED', 'bad-amount', 'bad-amount', ?)
                """, java.sql.Timestamp.from(Instant.now())));
    }

    @Test
    void databaseRejectsDuplicateIdempotencyKeys() {
        createTransaction("duplicate-key", "one", null);

        assertThrows(DataIntegrityViolationException.class,
                () -> createTransaction("duplicate-key", "two", null));
    }

    @Test
    void databaseRejectsDuplicateIdempotencyKeyAcrossOperationTypes() {
        createTransaction("globally-unique-key", "deposit:1", null);

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO financial_transactions
                    (transaction_type, amount, status, idempotency_key, request_fingerprint, created_at)
                VALUES ('WITHDRAWAL', 10.00, 'COMPLETED', 'globally-unique-key', 'withdrawal:1', ?)
                """, java.sql.Timestamp.from(Instant.now())));
    }

    @Test
    void databaseRejectsDuplicateReversalRelationship() {
        FinancialTransaction original = createTransaction("original", "original", null);
        createTransaction("first-reversal", "reversal", original);

        assertThrows(DataIntegrityViolationException.class,
                () -> createTransaction("second-reversal", "second", original));
    }

    @Test
    void ledgerAccountRejectsDuplicateCustomerAccountMapping() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount mapping = createLedgerAccount(account);

        LedgerAccount duplicateAccountMapping = new LedgerAccount();
        duplicateAccountMapping.setAccount(account);
        duplicateAccountMapping.setCode("CUSTOMER-DUPLICATE");
        duplicateAccountMapping.setAccountType(LedgerAccountType.CUSTOMER);
        assertThrows(DataIntegrityViolationException.class,
                () -> ledgerAccountRepository.saveAndFlush(duplicateAccountMapping));
    }

    @Test
    void ledgerAccountRejectsDuplicateStableCode() {
        LedgerAccount duplicateCode = new LedgerAccount();
        duplicateCode.setAccount(null);
        duplicateCode.setCode("CASH_CLEARING");
        duplicateCode.setAccountType(LedgerAccountType.CASH_CLEARING);
        assertThrows(DataIntegrityViolationException.class,
                () -> ledgerAccountRepository.saveAndFlush(duplicateCode));
    }

    @Test
    void ledgerEntryAmountPersistsMaximumNumericBoundaryWithoutPrecisionLoss() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount ledgerAccount = createLedgerAccount(account);
        FinancialTransaction transaction = createTransaction("max-ledger-entry", "ledger:max", null);

        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(transaction);
        entry.setLedgerAccount(ledgerAccount);
        entry.setAmount(new BigDecimal("99999999999999999.99"));
        entry.setDirection(LedgerEntryDirection.DEBIT);

        LedgerEntry saved = ledgerEntryRepository.saveAndFlush(entry);
        entityManager.clear();

        LedgerEntry loaded = ledgerEntryRepository.findById(saved.getId()).orElseThrow();
        assertEquals(new BigDecimal("99999999999999999.99"), loaded.getAmount());
    }

    @Test
    void ledgerEntryDatabaseRejectsAmountAboveNumericBoundary() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount ledgerAccount = createLedgerAccount(account);
        FinancialTransaction transaction = createTransaction("over-max-ledger-entry", "ledger:over-max", null);

        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(transaction);
        entry.setLedgerAccount(ledgerAccount);
        entry.setAmount(new BigDecimal("100000000000000000.00"));
        entry.setDirection(LedgerEntryDirection.DEBIT);

        assertThrows(DataIntegrityViolationException.class,
                () -> ledgerEntryRepository.saveAndFlush(entry));

    }

    @Test
    void ledgerEntryDatabaseRejectsNonPositiveAmount() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount ledgerAccount = createLedgerAccount(account);
        FinancialTransaction transaction = createTransaction("ledger-checks", "ledger:1", null);

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO ledger_entries (transaction_id, ledger_account_id, amount, direction)
                VALUES (?, ?, 0.00, 'DEBIT')
                """, transaction.getId(), ledgerAccount.getId()));
    }

    @Test
    void ledgerEntryDatabaseRejectsInvalidDirection() {
        Customer customer = createCustomer();
        Account account = createAccount(customer);
        LedgerAccount ledgerAccount = createLedgerAccount(account);
        FinancialTransaction transaction = createTransaction("ledger-direction-check", "ledger:direction", null);

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO ledger_entries (transaction_id, ledger_account_id, amount, direction)
                VALUES (?, ?, 10.00, 'INVALID')
                """, transaction.getId(), ledgerAccount.getId()));
    }

    private Customer createCustomer() {
        Customer customer = new Customer();
        customer.setFirstName("Persistence");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        Instant now = Instant.now();
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        customerId = customerRepository.saveAndFlush(customer).getId();
        return customerRepository.findById(customerId).orElseThrow();
    }

    private Account createAccount(Customer customer) {
        Account account = new Account();
        account.setAccountNumber("ACC" + String.format("%012d", System.nanoTime()));
        account.setCustomer(customer);
        account.setType(AccountType.SAVINGS);
        account.setStatus(AccountStatus.ACTIVE);
        account.setBalance(new BigDecimal("0.00"));
        Instant now = Instant.now();
        account.setOpenedAt(now);
        account.setUpdatedAt(now);
        accountId = accountRepository.saveAndFlush(account).getId();
        return accountRepository.findById(accountId).orElseThrow();
    }

    private LedgerAccount createLedgerAccount(Account account) {
        LedgerAccount ledgerAccount = new LedgerAccount();
        ledgerAccount.setAccount(account);
        ledgerAccount.setCode("CUSTOMER-" + account.getId());
        ledgerAccount.setAccountType(LedgerAccountType.CUSTOMER);
        return ledgerAccountRepository.saveAndFlush(ledgerAccount);
    }

    private FinancialTransaction createTransaction(String key, String fingerprint,
                                                    FinancialTransaction reverses) {
        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(reverses == null ? TransactionType.DEPOSIT : TransactionType.REVERSAL);
        transaction.setAmount(new BigDecimal("100.00"));
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey(key);
        transaction.setRequestFingerprint(fingerprint);
        transaction.setReverses(reverses);
        transaction.setCreatedAt(Instant.now());
        return transactionRepository.saveAndFlush(transaction);
    }
}
