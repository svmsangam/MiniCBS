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
import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest
class FinancialTransactionRollbackIntegrationTest {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private FinancialTransactionService transactionService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Customer customer;
    private Account account;
    private Account destinationAccount;

    @BeforeEach
    void createCustomerAccountAndLedgerMapping() {
        removeRollbackTriggers();
        Instant now = Instant.now();
        customer = new Customer();
        customer.setFirstName("Rollback");
        customer.setLastName("Test");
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
        removeRollbackTriggers();
        if (account != null) deleteTransactionsForAccount(account.getId());
        if (destinationAccount != null) deleteTransactionsForAccount(destinationAccount.getId());
        deleteAccountAndMapping(account);
        deleteAccountAndMapping(destinationAccount);
        if (customer != null) customerRepository.deleteById(customer.getId());
    }

    private void deleteTransactionsForAccount(Long accountId) {
        java.util.List<Long> transactionIds = jdbcTemplate.queryForList("""
                SELECT DISTINCT le.transaction_id FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE la.account_id = ?
                """, Long.class, accountId);
        for (Long transactionId : transactionIds.stream().sorted(Comparator.reverseOrder()).toList()) {
            jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id = ?", transactionId);
            jdbcTemplate.update("DELETE FROM financial_transactions WHERE id = ?", transactionId);
        }
    }

    private void deleteAccountAndMapping(Account accountToDelete) {
        if (accountToDelete == null) {
            return;
        }
        ledgerAccountRepository.findByAccountId(accountToDelete.getId())
                .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
        accountRepository.deleteById(accountToDelete.getId());
    }

    @Test
    void depositRollsBackWhenTransactionPersistenceFails() {
        Baseline baseline = captureBaseline();
        installTransactionInsertTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit("rollback-deposit-tx", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenTransactionPersistenceFails() {
        Baseline baseline = captureBaseline();
        installTransactionInsertTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw("rollback-withdraw-tx", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void depositRollsBackWhenLedgerEntryPersistenceFailsAfterTransactionSave() {
        Baseline baseline = captureBaseline();
        installLedgerEntryInsertTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit("rollback-deposit-ledger", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenLedgerEntryPersistenceFailsAfterTransactionSave() {
        Baseline baseline = captureBaseline();
        installWithdrawalLedgerEntryTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw("rollback-withdraw-ledger", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void transferRollsBackWhenDestinationLedgerEntryPersistenceFailsAfterSourceDebitInsert() {
        Baseline baseline = captureBaseline();
        installTransferLedgerEntryTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.transfer("rollback-transfer-ledger", account.getId(),
                        destinationAccount.getId(), new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void depositRollsBackWhenAccountBalancePersistenceFailsAfterLedgerWrites() {
        Baseline baseline = captureBaseline();
        installAccountUpdateTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit("rollback-deposit-account", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void withdrawalRollsBackWhenAccountBalancePersistenceFailsAfterLedgerWrites() {
        Baseline baseline = captureBaseline();
        installAccountUpdateTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.withdraw("rollback-withdraw-account", account.getId(),
                        new BigDecimal("25.00")));

        assertUnchanged(baseline);
        assertClearingLedgerIntact();
    }

    @Test
    void reversalRollsBackWhenTransactionPersistenceFails() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "rollback-reversal-deposit-tx", account.getId(), new BigDecimal("25.00"));
        Baseline baseline = captureBaseline();
        installReversalTransactionInsertTrigger(deposit.getId());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.reverse(deposit.getId()));

        assertUnchanged(baseline);
        assertOriginalDepositIntact(deposit.getId());
        assertFalse(transactionRepository.existsByReversesId(deposit.getId()));
        assertClearingLedgerIntact();
    }

    @Test
    void reversalRollsBackWhenLedgerEntryPersistenceFailsAfterTransactionSave() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "rollback-reversal-deposit-ledger", account.getId(), new BigDecimal("25.00"));
        Baseline baseline = captureBaseline();
        installReversalLedgerEntryInsertTrigger(deposit.getId());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.reverse(deposit.getId()));

        assertUnchanged(baseline);
        assertOriginalDepositIntact(deposit.getId());
        assertFalse(transactionRepository.existsByReversesId(deposit.getId()));
        assertClearingLedgerIntact();
    }

    @Test
    void reversalRollsBackWhenAccountBalancePersistenceFailsAfterLedgerWrites() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "rollback-reversal-deposit-account", account.getId(), new BigDecimal("25.00"));
        Baseline baseline = captureBaseline();
        installAccountUpdateTrigger();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.reverse(deposit.getId()));

        assertUnchanged(baseline);
        assertOriginalDepositIntact(deposit.getId());
        assertFalse(transactionRepository.existsByReversesId(deposit.getId()));
        assertClearingLedgerIntact();
    }

    private void installReversalTransactionInsertTrigger(Long originalTransactionId) {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_transaction_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.reverses_transaction_id = " + originalTransactionId + " THEN "
                + "RAISE EXCEPTION 'forced reversal transaction insert failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_transaction_insert "
                + "BEFORE INSERT ON financial_transactions "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_transaction_insert()");
    }

    private void installReversalLedgerEntryInsertTrigger(Long originalTransactionId) {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_ledger_entry_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ DECLARE customer_mapping_id BIGINT; reversed_id BIGINT; BEGIN "
                + "SELECT id INTO customer_mapping_id FROM ledger_accounts WHERE account_id = "
                + account.getId() + " LIMIT 1; "
                + "SELECT reverses_transaction_id INTO reversed_id FROM financial_transactions "
                + "WHERE id = NEW.transaction_id; "
                + "IF reversed_id = " + originalTransactionId + " "
                + "AND NEW.ledger_account_id = customer_mapping_id AND NEW.direction = 'DEBIT' THEN "
                + "RAISE EXCEPTION 'forced reversal customer debit insert failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_ledger_entry_insert "
                + "BEFORE INSERT ON ledger_entries "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_ledger_entry_insert()");
    }

    private void assertOriginalDepositIntact(Long transactionId) {
        FinancialTransaction original = transactionRepository.findById(transactionId).orElseThrow();
        assertEquals(TransactionType.DEPOSIT, original.getType());
        assertEquals(TransactionStatus.COMPLETED, original.getStatus());
        assertEquals(new BigDecimal("25.00"), original.getAmount());
        assertEquals(2, ledgerEntryRepository.findAllByTransactionId(transactionId).size());
    }

    private void installTransactionInsertTrigger() {
        String fingerprintPrefix = account.getId() + ":";
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_transaction_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.request_fingerprint LIKE 'DEPOSIT:" + fingerprintPrefix + "%' "
                + "OR NEW.request_fingerprint LIKE 'WITHDRAWAL:" + fingerprintPrefix + "%' THEN "
                + "RAISE EXCEPTION 'forced transaction insert failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_transaction_insert "
                + "BEFORE INSERT ON financial_transactions "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_transaction_insert()");
    }

    private void installLedgerEntryInsertTrigger() {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_ledger_entry_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ DECLARE customer_mapping_id BIGINT; clearing_mapping_id BIGINT; BEGIN "
                + "SELECT id INTO customer_mapping_id FROM ledger_accounts WHERE account_id = " + account.getId() + " LIMIT 1; "
                + "SELECT id INTO clearing_mapping_id FROM ledger_accounts WHERE code = 'CASH_CLEARING' LIMIT 1; "
                + "IF NEW.ledger_account_id = customer_mapping_id AND NEW.direction = 'CREDIT' THEN "
                + "RAISE EXCEPTION 'forced customer credit insert failure' USING ERRCODE='23514'; END IF; "
                + "IF NEW.ledger_account_id = clearing_mapping_id AND NEW.direction = 'DEBIT' THEN "
                + "RETURN NEW; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_ledger_entry_insert "
                + "BEFORE INSERT ON ledger_entries "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_ledger_entry_insert()");
    }

    private void installWithdrawalLedgerEntryTrigger() {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_ledger_entry_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ DECLARE clearing_mapping_id BIGINT; transaction_fingerprint TEXT; BEGIN "
                + "SELECT id INTO clearing_mapping_id FROM ledger_accounts WHERE code = 'CASH_CLEARING' LIMIT 1; "
                + "SELECT request_fingerprint INTO transaction_fingerprint FROM financial_transactions WHERE id = NEW.transaction_id; "
                + "IF NEW.ledger_account_id = clearing_mapping_id AND NEW.direction = 'CREDIT' "
                + "AND transaction_fingerprint LIKE 'WITHDRAWAL:" + account.getId() + ":%' THEN "
                + "RAISE EXCEPTION 'forced clearing credit insert failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_ledger_entry_insert "
                + "BEFORE INSERT ON ledger_entries "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_ledger_entry_insert()");
    }

    private void installTransferLedgerEntryTrigger() {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_ledger_entry_insert() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ DECLARE destination_mapping_id BIGINT; transaction_fingerprint TEXT; BEGIN "
                + "SELECT id INTO destination_mapping_id FROM ledger_accounts WHERE account_id = " + destinationAccount.getId() + " LIMIT 1; "
                + "SELECT request_fingerprint INTO transaction_fingerprint FROM financial_transactions WHERE id = NEW.transaction_id; "
                + "IF NEW.ledger_account_id = destination_mapping_id AND NEW.direction = 'CREDIT' "
                + "AND transaction_fingerprint LIKE 'TRANSFER:" + account.getId() + ":" + destinationAccount.getId() + ":%' THEN "
                + "RAISE EXCEPTION 'forced transfer destination credit insert failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_ledger_entry_insert "
                + "BEFORE INSERT ON ledger_entries "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_ledger_entry_insert()");
    }

    private void installAccountUpdateTrigger() {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION minicbs_fail_account_update() "
                + "RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.id = " + account.getId() + " THEN "
                + "RAISE EXCEPTION 'forced account update failure' USING ERRCODE='23514'; END IF; "
                + "RETURN NEW; END $$");
        jdbcTemplate.execute("CREATE TRIGGER tr_fail_account_update "
                + "BEFORE UPDATE ON accounts "
                + "FOR EACH ROW EXECUTE FUNCTION minicbs_fail_account_update()");
    }

    private void removeRollbackTriggers() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS tr_fail_transaction_insert ON financial_transactions");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS tr_fail_ledger_entry_insert ON ledger_entries");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS tr_fail_account_update ON accounts");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS minicbs_fail_transaction_insert()");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS minicbs_fail_ledger_entry_insert()");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS minicbs_fail_account_update()");
    }

    private Baseline captureBaseline() {
        return new Baseline(
                accountRepository.findById(account.getId()).orElseThrow().getBalance(),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance(),
                transactionRepository.count(),
                ledgerEntryRepository.count(),
                ledgerAccountRepository.count());
    }

    private void assertUnchanged(Baseline baseline) {
        assertEquals(baseline.balance(),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(baseline.destinationBalance(),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(baseline.transactionCount(), transactionRepository.count());
        assertEquals(baseline.ledgerEntryCount(), ledgerEntryRepository.count());
        assertEquals(baseline.ledgerAccountCount(), ledgerAccountRepository.count());
    }

    private void assertClearingLedgerIntact() {
        LedgerAccount clearing = ledgerAccountRepository.findByCode("CASH_CLEARING").orElseThrow();
        assertEquals(LedgerAccountType.CASH_CLEARING, clearing.getAccountType());
        assertNull(clearing.getAccount());
    }

    private record Baseline(BigDecimal balance, BigDecimal destinationBalance, long transactionCount,
                            long ledgerEntryCount, long ledgerAccountCount) {
    }
}
