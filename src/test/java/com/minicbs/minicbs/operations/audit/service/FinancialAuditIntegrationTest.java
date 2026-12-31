package com.minicbs.minicbs.operations.audit.service;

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
import com.minicbs.minicbs.operations.CorrelationIdFilter;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionNotFoundException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import com.minicbs.minicbs.transaction.service.FinancialTransactionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class FinancialAuditIntegrationTest {

    private static final String MDC_KEY = CorrelationIdFilter.CORRELATION_ID_MDC_KEY;

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private FinancialTransactionService transactionService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String correlationId;
    private Customer customer;
    private Account account;
    private Account destinationAccount;

    @BeforeEach
    void setUp() {
        correlationId = "financial-audit-" + UUID.randomUUID();
        MDC.put(MDC_KEY, correlationId);
        removeAuditFailureTrigger();

        Instant now = Instant.now();
        customer = new Customer();
        customer.setFirstName("FinancialAudit" + UUID.randomUUID());
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        customer = customerRepository.saveAndFlush(customer);

        long accountSequence = System.nanoTime();
        account = createAccount("ACC" + String.format("%012d", accountSequence), now);
        destinationAccount = createAccount("ACC" + String.format("%012d", accountSequence + 1), now);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        removeAuditFailureTrigger();
        deleteTransactionsForAccount(account.getId());
        deleteTransactionsForAccount(destinationAccount.getId());
        deleteAccountAndMapping(account);
        deleteAccountAndMapping(destinationAccount);
        customerRepository.deleteById(customer.getId());
        jdbcTemplate.update("DELETE FROM audit_events WHERE correlation_id = ?", correlationId);
    }

    @Test
    void depositRecordsOneDepositCompletedEvent() {
        FinancialTransactionResponse transaction = transactionService.deposit(
                "audit-deposit-" + correlationId, account.getId(), new BigDecimal("25.00"));

        List<Map<String, Object>> rows = auditRows(transaction.getId());
        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("DEPOSIT_COMPLETED", row.get("event_type"));
        assertEquals("FINANCIAL_TRANSACTION", row.get("entity_type"));
        assertEquals(transaction.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
    }

    @Test
    void withdrawalRecordsOneWithdrawalCompletedEvent() {
        FinancialTransactionResponse transaction = transactionService.withdraw(
                "audit-withdraw-" + correlationId, account.getId(), new BigDecimal("25.00"));

        List<Map<String, Object>> rows = auditRows(transaction.getId());
        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("WITHDRAWAL_COMPLETED", row.get("event_type"));
        assertEquals("FINANCIAL_TRANSACTION", row.get("entity_type"));
        assertEquals(transaction.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
    }

    @Test
    void transferRecordsOneTransferCompletedEvent() {
        FinancialTransactionResponse transaction = transactionService.transfer(
                "audit-transfer-" + correlationId, account.getId(), destinationAccount.getId(),
                new BigDecimal("25.00"));

        List<Map<String, Object>> rows = auditRows(transaction.getId());
        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("TRANSFER_COMPLETED", row.get("event_type"));
        assertEquals("FINANCIAL_TRANSACTION", row.get("entity_type"));
        assertEquals(transaction.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
    }

    @Test
    void reversalRecordsOneTransactionReversedEventForResultingTransaction() {
        FinancialTransactionResponse original = transactionService.deposit(
                "audit-reversal-original-" + correlationId, account.getId(), new BigDecimal("25.00"));

        FinancialTransactionResponse reversal = transactionService.reverse(original.getId());

        assertEquals(List.of("DEPOSIT_COMPLETED"),
                eventTypes(auditRows(original.getId())));
        List<Map<String, Object>> reversalRows = auditRows(reversal.getId());
        assertEquals(1, reversalRows.size());
        Map<String, Object> row = reversalRows.get(0);
        assertEquals("TRANSACTION_REVERSED", row.get("event_type"));
        assertEquals("FINANCIAL_TRANSACTION", row.get("entity_type"));
        assertEquals(reversal.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
    }

    @Test
    void idempotentReplaysDoNotCreateAdditionalAuditEvents() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "audit-idem-deposit-" + correlationId, account.getId(), new BigDecimal("25.00"));
        FinancialTransactionResponse withdrawal = transactionService.withdraw(
                "audit-idem-withdraw-" + correlationId, account.getId(), new BigDecimal("25.00"));
        FinancialTransactionResponse transfer = transactionService.transfer(
                "audit-idem-transfer-" + correlationId, account.getId(), destinationAccount.getId(),
                new BigDecimal("25.00"));
        assertEquals(3L, countAuditEventsForCorrelation());

        FinancialTransactionResponse depositReplay = transactionService.deposit(
                "audit-idem-deposit-" + correlationId, account.getId(), new BigDecimal("25.00"));
        FinancialTransactionResponse withdrawalReplay = transactionService.withdraw(
                "audit-idem-withdraw-" + correlationId, account.getId(), new BigDecimal("25.00"));
        FinancialTransactionResponse transferReplay = transactionService.transfer(
                "audit-idem-transfer-" + correlationId, account.getId(), destinationAccount.getId(),
                new BigDecimal("25.00"));

        assertEquals(deposit.getId(), depositReplay.getId());
        assertEquals(withdrawal.getId(), withdrawalReplay.getId());
        assertEquals(transfer.getId(), transferReplay.getId());
        assertEquals(3L, countAuditEventsForCorrelation());
        assertEquals(List.of("DEPOSIT_COMPLETED"), eventTypes(auditRows(deposit.getId())));
        assertEquals(List.of("WITHDRAWAL_COMPLETED"), eventTypes(auditRows(withdrawal.getId())));
        assertEquals(List.of("TRANSFER_COMPLETED"), eventTypes(auditRows(transfer.getId())));
    }

    @Test
    void rejectedOperationsCreateNoAuditEvents() {
        assertThrows(TransactionValidationException.class, () ->
                transactionService.deposit("audit-reject-invalid-" + correlationId, account.getId(),
                        BigDecimal.ZERO));
        assertThrows(TransactionConflictException.class, () ->
                transactionService.withdraw("audit-reject-funds-" + correlationId, account.getId(),
                        new BigDecimal("200.00")));
        assertThrows(TransactionValidationException.class, () ->
                transactionService.transfer("audit-reject-same-" + correlationId,
                        account.getId(), account.getId(), new BigDecimal("25.00")));
        assertThrows(TransactionNotFoundException.class, () ->
                transactionService.reverse(Long.MAX_VALUE));

        assertEquals(0L, countAuditEventsForCorrelation());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
    }

    @Test
    void auditInsertFailureRollsBackDeposit() {
        Baseline baseline = captureBaseline();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                transactionService.deposit("audit-fail-deposit-" + correlationId, account.getId(),
                        new BigDecimal("25.00")));

        assertBaselineUnchanged(baseline);
        assertEquals(0L, countAuditEventsForCorrelation());
    }

    @Test
    void auditInsertFailureRollsBackWithdrawal() {
        Baseline baseline = captureBaseline();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                transactionService.withdraw("audit-fail-withdraw-" + correlationId, account.getId(),
                        new BigDecimal("25.00")));

        assertBaselineUnchanged(baseline);
        assertEquals(0L, countAuditEventsForCorrelation());
    }

    @Test
    void auditInsertFailureRollsBackTransfer() {
        Baseline baseline = captureBaseline();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                transactionService.transfer("audit-fail-transfer-" + correlationId,
                        account.getId(), destinationAccount.getId(), new BigDecimal("25.00")));

        assertBaselineUnchanged(baseline);
        assertEquals(0L, countAuditEventsForCorrelation());
    }

    @Test
    void auditInsertFailureRollsBackReversal() {
        FinancialTransactionResponse original = transactionService.deposit(
                "audit-fail-reversal-original-" + correlationId, account.getId(), new BigDecimal("25.00"));
        Baseline baseline = captureBaseline();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                transactionService.reverse(original.getId()));

        assertBaselineUnchanged(baseline);
        assertFalse(transactionRepository.existsByReversesId(original.getId()));
        assertEquals(1L, countAuditEventsForCorrelation());
        assertEquals(List.of("DEPOSIT_COMPLETED"), eventTypes(auditRows(original.getId())));
        assertEquals(List.of(), eventTypes(auditRowsForEventType("TRANSACTION_REVERSED")));
    }

    private Account createAccount(String accountNumber, Instant now) {
        Account created = new Account();
        created.setAccountNumber(accountNumber);
        created.setCustomer(customer);
        created.setType(AccountType.SAVINGS);
        created.setStatus(AccountStatus.ACTIVE);
        created.setBalance(new BigDecimal("100.00"));
        created.setOpenedAt(now);
        created.setUpdatedAt(now);
        created = accountRepository.saveAndFlush(created);

        LedgerAccount ledgerAccount = new LedgerAccount();
        ledgerAccount.setAccount(created);
        ledgerAccount.setCode("CUSTOMER-" + created.getId());
        ledgerAccount.setAccountType(LedgerAccountType.CUSTOMER);
        ledgerAccountRepository.saveAndFlush(ledgerAccount);
        return created;
    }

    private void deleteTransactionsForAccount(Long accountId) {
        List<Long> transactionIds = jdbcTemplate.queryForList("""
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
        ledgerAccountRepository.findByAccountId(accountToDelete.getId())
                .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
        accountRepository.deleteById(accountToDelete.getId());
    }

    private List<Map<String, Object>> auditRows(Long transactionId) {
        return jdbcTemplate.queryForList("""
                SELECT event_type, entity_type, entity_reference, occurred_at, actor_reference, correlation_id
                FROM audit_events
                WHERE entity_type = 'FINANCIAL_TRANSACTION' AND entity_reference = ?
                ORDER BY id
                """, transactionId);
    }

    private List<Map<String, Object>> auditRowsForEventType(String eventType) {
        return jdbcTemplate.queryForList("""
                SELECT event_type, entity_type, entity_reference, occurred_at, actor_reference, correlation_id
                FROM audit_events
                WHERE correlation_id = ? AND event_type = ?
                ORDER BY id
                """, correlationId, eventType);
    }

    private List<String> eventTypes(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> (String) row.get("event_type")).toList();
    }

    private long countAuditEventsForCorrelation() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_events WHERE correlation_id = ?", Long.class, correlationId);
        return count == null ? 0L : count;
    }

    private Baseline captureBaseline() {
        return new Baseline(
                accountRepository.findById(account.getId()).orElseThrow().getBalance(),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance(),
                transactionRepository.count(),
                ledgerEntryRepository.count(),
                countAuditEventsForCorrelation());
    }

    private void assertBaselineUnchanged(Baseline baseline) {
        assertEquals(baseline.accountBalance(),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(baseline.destinationBalance(),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(baseline.transactionCount(), transactionRepository.count());
        assertEquals(baseline.ledgerEntryCount(), ledgerEntryRepository.count());
        assertEquals(baseline.auditCount(), countAuditEventsForCorrelation());
    }

    private void installAuditFailureTrigger() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION minicbs_fail_financial_audit_event_insert()
                RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.correlation_id = '%s' THEN
                        RAISE EXCEPTION 'forced financial audit event insert failure'
                            USING ERRCODE = '23514';
                    END IF;
                    RETURN NEW;
                END $$
                """.formatted(correlationId.replace("'", "''")));
        jdbcTemplate.execute("""
                CREATE TRIGGER tr_fail_financial_audit_event_insert
                BEFORE INSERT ON audit_events
                FOR EACH ROW EXECUTE FUNCTION minicbs_fail_financial_audit_event_insert()
                """);
    }

    private void removeAuditFailureTrigger() {
        jdbcTemplate.execute(
                "DROP TRIGGER IF EXISTS tr_fail_financial_audit_event_insert ON audit_events");
        jdbcTemplate.execute(
                "DROP FUNCTION IF EXISTS minicbs_fail_financial_audit_event_insert()");
    }

    private record Baseline(BigDecimal accountBalance, BigDecimal destinationBalance,
                            long transactionCount, long ledgerEntryCount, long auditCount) {
    }
}
