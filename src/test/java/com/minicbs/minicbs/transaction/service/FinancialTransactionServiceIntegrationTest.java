package com.minicbs.minicbs.transaction.service;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionHistoryResponse;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.entity.LedgerEntry;
import com.minicbs.minicbs.transaction.entity.LedgerEntryDirection;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionNotFoundException;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    private Account destinationAccount;
    private final List<Long> createdTransactionIds = new ArrayList<>();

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
    void depositActiveAccountUpdatesBalanceAndCreatesBalancedEntries() {
        FinancialTransactionResponse response = transactionService.deposit(
                "deposit-active-key", account.getId(), new BigDecimal("25.50"));

        createdTransactionIds.add(response.getId());

        Account loaded = accountRepository.findById(account.getId()).orElseThrow();
        assertEquals(new BigDecimal("125.50"), loaded.getBalance());
        assertDepositPosting(response.getId());
    }

    @Test
    void depositSuspendedAccountUpdatesBalanceAndCreatesBalancedEntries() {
        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);

        FinancialTransactionResponse response = transactionService.deposit(
                "deposit-suspended-key", account.getId(), new BigDecimal("25.50"));

        createdTransactionIds.add(response.getId());

        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertDepositPosting(response.getId());
    }

    @Test
    void withdrawalActiveAccountUpdatesBalanceAndCreatesBalancedEntries() {
        FinancialTransactionResponse response = transactionService.withdraw(
                "withdrawal-key", account.getId(), new BigDecimal("25.50"));

        createdTransactionIds.add(response.getId());

        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertWithdrawalPosting(response.getId());
    }

    @Test
    void transferBetweenActiveAccountsUpdatesBothBalancesAndCreatesBalancedCustomerEntries() {
        FinancialTransactionResponse response = transactionService.transfer(
                "transfer-key", destinationAccount.getId(), account.getId(), new BigDecimal("25.5"));

        createdTransactionIds.add(response.getId());

        assertEquals(TransactionType.TRANSFER, response.getType());
        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(new BigDecimal("25.50"), response.getAmount());
        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());

        FinancialTransaction persisted = transactionRepository.findById(response.getId()).orElseThrow();
        assertEquals(TransactionType.TRANSFER, persisted.getType());
        assertEquals(TransactionStatus.COMPLETED, persisted.getStatus());
        assertEquals(new BigDecimal("25.50"), persisted.getAmount());
        assertEquals("TRANSFER:" + destinationAccount.getId() + ":" + account.getId() + ":25.50",
                persisted.getRequestFingerprint());
        assertEquals("transfer-key", persisted.getIdempotencyKey());
        assertTransferPosting(response.getId(), destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));
    }

    @Test
    void rejectedTransfersLeaveBalancesTransactionsAndLedgerEntriesUnchanged() {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        Long sourceId = account.getId();
        Long destinationId = destinationAccount.getId();

        assertThrows(TransactionValidationException.class,
                () -> transactionService.transfer("reject-same-account", sourceId, sourceId,
                        new BigDecimal("25.00")));
        assertThrows(AccountNotFoundException.class,
                () -> transactionService.transfer("reject-unknown-source", 999999999L, destinationId,
                        new BigDecimal("25.00")));
        assertThrows(AccountNotFoundException.class,
                () -> transactionService.transfer("reject-unknown-destination", sourceId, 999999999L,
                        new BigDecimal("25.00")));

        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.transfer("reject-suspended-source", sourceId, destinationId,
                        new BigDecimal("25.00")));
        account.setStatus(AccountStatus.ACTIVE);
        account = accountRepository.saveAndFlush(account);

        destinationAccount.setStatus(AccountStatus.SUSPENDED);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.transfer("reject-suspended-destination", sourceId, destinationId,
                        new BigDecimal("25.00")));
        destinationAccount.setStatus(AccountStatus.ACTIVE);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);

        account.setBalance(new BigDecimal("10.00"));
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.transfer("reject-insufficient-funds", sourceId, destinationId,
                        new BigDecimal("25.00")));
        account.setBalance(new BigDecimal("100.00"));
        account = accountRepository.saveAndFlush(account);

        destinationAccount.setBalance(new BigDecimal("99999999999999999.98"));
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.transfer("reject-destination-overflow", sourceId, destinationId,
                        new BigDecimal("0.02")));
        destinationAccount.setBalance(new BigDecimal("100.00"));
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);

        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(sourceId).orElseThrow().getBalance());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(destinationId).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void withdrawalSuspendedAndInsufficientFundsLeaveNoFinancialChanges() {
        long transactionCount = transactionRepository.count();

        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.withdraw("withdraw-suspended", account.getId(), new BigDecimal("25.00")));

        account.setStatus(AccountStatus.ACTIVE);
        account.setBalance(new BigDecimal("10.00"));
        account = accountRepository.saveAndFlush(account);
        assertThrows(TransactionConflictException.class,
                () -> transactionService.withdraw("withdraw-insufficient", account.getId(), new BigDecimal("25.00")));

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
                    () -> transactionService.deposit("invalid-deposit", account.getId(), amount));
            assertThrows(TransactionValidationException.class,
                    () -> transactionService.transfer("invalid-transfer", account.getId(),
                            destinationAccount.getId(), amount));
        }
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(transactionCount, transactionRepository.count());
    }

    @Test
    void depositRejectsBalanceOverflowWithoutFinancialChanges() {
        account.setBalance(new BigDecimal("99999999999999999.98"));
        account = accountRepository.saveAndFlush(account);
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        assertThrows(TransactionConflictException.class,
                () -> transactionService.deposit("deposit-overflow-key", account.getId(),
                        new BigDecimal("0.02")));

        assertEquals(new BigDecimal("99999999999999999.98"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void ledgerPersistenceFailureRollsBackBalanceTransactionAndEntries() {
        long balanceBefore = 100;
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        doThrow(new DataIntegrityViolationException("forced ledger persistence failure"))
                .when(ledgerEntryRepositorySpy)
                .saveAllAndFlush(any());

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionService.deposit("ledger-failure-key", account.getId(), new BigDecimal("25.00")));

        assertEquals(BigDecimal.valueOf(balanceBefore).setScale(2),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
    }

    @Test
    void identicalDepositRetryReturnsOriginalResultAndAppliesEffectsOnce() {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        FinancialTransactionResponse first = transactionService.deposit(
                "idempotent-deposit-key", account.getId(), new BigDecimal("25.5"));
        createdTransactionIds.add(first.getId());
        FinancialTransactionResponse retry = transactionService.deposit(
                "idempotent-deposit-key", account.getId(), new BigDecimal("25.50"));

        assertEquals(first.getId(), retry.getId());
        assertEquals(first.getType(), retry.getType());
        assertEquals(first.getAmount(), retry.getAmount());
        assertEquals(first.getStatus(), retry.getStatus());
        assertEquals(first.getCreatedAt(), retry.getCreatedAt());
        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore + 1, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
        FinancialTransaction persisted = transactionRepository.findById(first.getId()).orElseThrow();
        assertEquals("idempotent-deposit-key", persisted.getIdempotencyKey());
        assertEquals("DEPOSIT:" + account.getId() + ":25.50", persisted.getRequestFingerprint());
    }

    @Test
    void identicalWithdrawalRetryReturnsOriginalResultAndAppliesEffectsOnce() {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        FinancialTransactionResponse first = transactionService.withdraw(
                "idempotent-withdrawal-key", account.getId(), new BigDecimal("25.5"));
        createdTransactionIds.add(first.getId());
        FinancialTransactionResponse retry = transactionService.withdraw(
                "idempotent-withdrawal-key", account.getId(), new BigDecimal("25.50"));

        assertEquals(first.getId(), retry.getId());
        assertEquals(first.getType(), retry.getType());
        assertEquals(first.getAmount(), retry.getAmount());
        assertEquals(first.getStatus(), retry.getStatus());
        assertEquals(first.getCreatedAt(), retry.getCreatedAt());
        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore + 1, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
        FinancialTransaction persisted = transactionRepository.findById(first.getId()).orElseThrow();
        assertEquals("idempotent-withdrawal-key", persisted.getIdempotencyKey());
        assertEquals("WITHDRAWAL:" + account.getId() + ":25.50", persisted.getRequestFingerprint());
    }

    @Test
    void identicalTransferRetryReturnsOriginalResultAndAppliesEffectsOnce() {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        FinancialTransactionResponse first = transactionService.transfer(
                "idempotent-transfer-key", destinationAccount.getId(), account.getId(),
                new BigDecimal("25.5"));
        createdTransactionIds.add(first.getId());
        FinancialTransactionResponse retry = transactionService.transfer(
                "idempotent-transfer-key", destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));

        assertEquals(first.getId(), retry.getId());
        assertEquals(first.getType(), retry.getType());
        assertEquals(first.getAmount(), retry.getAmount());
        assertEquals(first.getStatus(), retry.getStatus());
        assertEquals(first.getCreatedAt(), retry.getCreatedAt());
        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("125.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore + 1, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
        FinancialTransaction persisted = transactionRepository.findById(first.getId()).orElseThrow();
        assertEquals("idempotent-transfer-key", persisted.getIdempotencyKey());
        assertEquals("TRANSFER:" + destinationAccount.getId() + ":" + account.getId() + ":25.50",
                persisted.getRequestFingerprint());
    }

    @Test
    void mismatchedIdempotencyKeyReuseConflictsWithoutFinancialChanges() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "shared-integration-key", account.getId(), new BigDecimal("25.00"));
        createdTransactionIds.add(deposit.getId());
        long transactionCountAfterDeposit = transactionRepository.count();
        long ledgerEntryCountAfterDeposit = ledgerEntryRepository.count();

        assertThrows(TransactionConflictException.class,
                () -> transactionService.deposit("shared-integration-key", account.getId(),
                        new BigDecimal("26.00")));
        assertThrows(TransactionConflictException.class,
                () -> transactionService.deposit("shared-integration-key", destinationAccount.getId(),
                        new BigDecimal("25.00")));
        assertThrows(TransactionConflictException.class,
                () -> transactionService.withdraw("shared-integration-key", account.getId(),
                        new BigDecimal("25.00")));
        assertThrows(TransactionConflictException.class,
                () -> transactionService.transfer("shared-integration-key", account.getId(),
                        destinationAccount.getId(), new BigDecimal("25.00")));

        assertEquals(new BigDecimal("125.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountAfterDeposit, transactionRepository.count());
        assertEquals(ledgerEntryCountAfterDeposit, ledgerEntryRepository.count());
        assertEquals(deposit.getId(),
                transactionRepository.findByIdempotencyKey("shared-integration-key").orElseThrow().getId());
    }

    @Test
    void transactionDetailAndAccountHistoryExposeAffectedAccountsAndFilterByAccount() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "detail-history-deposit", account.getId(), new BigDecimal("10.00"));
        FinancialTransactionResponse withdrawal = transactionService.withdraw(
                "detail-history-withdrawal", account.getId(), new BigDecimal("5.00"));
        FinancialTransactionResponse transfer = transactionService.transfer(
                "detail-history-transfer", destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));
        createdTransactionIds.addAll(List.of(deposit.getId(), withdrawal.getId(), transfer.getId()));

        FinancialTransactionResponse detail = transactionService.findById(transfer.getId());
        FinancialTransaction persisted = transactionRepository.findById(transfer.getId()).orElseThrow();
        assertEquals(persisted.getId(), detail.getId());
        assertEquals(TransactionType.TRANSFER, detail.getType());
        assertEquals(new BigDecimal("25.50"), detail.getAmount());
        assertEquals(TransactionStatus.COMPLETED, detail.getStatus());
        assertEquals(persisted.getCreatedAt(), detail.getCreatedAt());
        Long lowerAccountId = Math.min(account.getId(), destinationAccount.getId());
        Long higherAccountId = Math.max(account.getId(), destinationAccount.getId());
        assertEquals(List.of(lowerAccountId, higherAccountId), detail.getAffectedAccountIds());

        FinancialTransactionHistoryResponse accountHistory =
                transactionService.findAccountHistory(account.getId(), 0, 20);
        assertEquals(3, accountHistory.getContent().size());
        assertEquals(3L, accountHistory.getTotalElements());
        FinancialTransactionResponse depositEntry = accountHistory.getContent().stream()
                .filter(entry -> entry.getId().equals(deposit.getId()))
                .findFirst().orElseThrow();
        assertEquals(List.of(account.getId()), depositEntry.getAffectedAccountIds());
        FinancialTransactionResponse withdrawalEntry = accountHistory.getContent().stream()
                .filter(entry -> entry.getId().equals(withdrawal.getId()))
                .findFirst().orElseThrow();
        assertEquals(List.of(account.getId()), withdrawalEntry.getAffectedAccountIds());
        FinancialTransactionResponse transferEntry = accountHistory.getContent().stream()
                .filter(entry -> entry.getId().equals(transfer.getId()))
                .findFirst().orElseThrow();
        assertEquals(List.of(lowerAccountId, higherAccountId), transferEntry.getAffectedAccountIds());

        FinancialTransactionHistoryResponse destinationHistory =
                transactionService.findAccountHistory(destinationAccount.getId(), 0, 20);
        assertEquals(1, destinationHistory.getContent().size());
        assertEquals(1L, destinationHistory.getTotalElements());
        assertEquals(transfer.getId(), destinationHistory.getContent().get(0).getId());
        assertEquals(List.of(lowerAccountId, higherAccountId),
                destinationHistory.getContent().get(0).getAffectedAccountIds());

        assertThrows(TransactionNotFoundException.class,
                () -> transactionService.findById(999999999L));
    }

    @Test
    void depositReversalOnActiveAccountRestoresBalanceAndPreservesOriginalHistory() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "reversal-deposit-key", account.getId(), new BigDecimal("25.50"));
        createdTransactionIds.add(deposit.getId());
        FinancialTransaction originalBefore = transactionRepository.findById(deposit.getId()).orElseThrow();

        FinancialTransactionResponse reversal = transactionService.reverse(deposit.getId());
        createdTransactionIds.add(reversal.getId());

        assertEquals(TransactionType.REVERSAL, reversal.getType());
        assertEquals(new BigDecimal("25.50"), reversal.getAmount());
        assertEquals(TransactionStatus.COMPLETED, reversal.getStatus());
        assertEquals(List.of(account.getId()), reversal.getAffectedAccountIds());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());

        FinancialTransaction persistedReversal = transactionRepository.findById(reversal.getId()).orElseThrow();
        assertEquals(TransactionType.REVERSAL, persistedReversal.getType());
        assertEquals(deposit.getId(), persistedReversal.getReverses().getId());
        assertEquals("REVERSAL:" + deposit.getId(), persistedReversal.getIdempotencyKey());
        assertEquals("REVERSAL:" + deposit.getId(), persistedReversal.getRequestFingerprint());

        FinancialTransaction originalAfter = transactionRepository.findById(deposit.getId()).orElseThrow();
        assertEquals(originalBefore.getType(), originalAfter.getType());
        assertEquals(originalBefore.getAmount(), originalAfter.getAmount());
        assertEquals(originalBefore.getStatus(), originalAfter.getStatus());
        assertEquals(originalBefore.getCreatedAt(), originalAfter.getCreatedAt());
        assertEquals(originalBefore.getIdempotencyKey(), originalAfter.getIdempotencyKey());
        assertEquals(originalBefore.getRequestFingerprint(), originalAfter.getRequestFingerprint());
        assertDepositPosting(deposit.getId());

        List<LedgerEntry> reversalEntries = ledgerEntryRepository.findAllByTransactionId(reversal.getId());
        assertEquals(2, reversalEntries.size());
        assertEntry(reversal.getId(), "CASH_CLEARING", "CREDIT", new BigDecimal("25.50"));
        assertEntry(reversal.getId(), "CUSTOMER-" + account.getId(), "DEBIT", new BigDecimal("25.50"));
        assertBalanced(reversalEntries);

        FinancialTransactionHistoryResponse history =
                transactionService.findAccountHistory(account.getId(), 0, 20);
        assertEquals(2L, history.getTotalElements());
        assertEquals(reversal.getId(), history.getContent().get(0).getId());
        assertEquals(deposit.getId(), history.getContent().get(1).getId());
    }

    @Test
    void withdrawalReversalOnSuspendedAccountRestoresBalanceAndPreservesOriginalPosting() {
        FinancialTransactionResponse withdrawal = transactionService.withdraw(
                "reversal-withdrawal-key", account.getId(), new BigDecimal("25.50"));
        createdTransactionIds.add(withdrawal.getId());
        account = accountRepository.findById(account.getId()).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);

        FinancialTransactionResponse reversal = transactionService.reverse(withdrawal.getId());
        createdTransactionIds.add(reversal.getId());

        assertEquals(TransactionType.REVERSAL, reversal.getType());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(AccountStatus.SUSPENDED,
                accountRepository.findById(account.getId()).orElseThrow().getStatus());
        assertWithdrawalPosting(withdrawal.getId());

        List<LedgerEntry> reversalEntries = ledgerEntryRepository.findAllByTransactionId(reversal.getId());
        assertEquals(2, reversalEntries.size());
        assertEntry(reversal.getId(), "CASH_CLEARING", "DEBIT", new BigDecimal("25.50"));
        assertEntry(reversal.getId(), "CUSTOMER-" + account.getId(), "CREDIT", new BigDecimal("25.50"));
        assertBalanced(reversalEntries);
    }

    @Test
    void transferReversalOnSuspendedAccountsRestoresBothBalancesAndInvertsCustomerEntries() {
        FinancialTransactionResponse transfer = transactionService.transfer(
                "reversal-transfer-key", destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));
        createdTransactionIds.add(transfer.getId());
        destinationAccount = accountRepository.findById(destinationAccount.getId()).orElseThrow();
        destinationAccount.setStatus(AccountStatus.SUSPENDED);
        destinationAccount = accountRepository.saveAndFlush(destinationAccount);
        account = accountRepository.findById(account.getId()).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        account = accountRepository.saveAndFlush(account);

        FinancialTransactionResponse reversal = transactionService.reverse(transfer.getId());
        createdTransactionIds.add(reversal.getId());

        assertEquals(TransactionType.REVERSAL, reversal.getType());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        Long lowerAccountId = Math.min(account.getId(), destinationAccount.getId());
        Long higherAccountId = Math.max(account.getId(), destinationAccount.getId());
        assertEquals(List.of(lowerAccountId, higherAccountId), reversal.getAffectedAccountIds());
        assertTransferPosting(transfer.getId(), destinationAccount.getId(), account.getId(),
                new BigDecimal("25.50"));

        List<LedgerEntry> reversalEntries = ledgerEntryRepository.findAllByTransactionId(reversal.getId());
        assertEquals(2, reversalEntries.size());
        assertEntry(reversal.getId(), "CUSTOMER-" + destinationAccount.getId(), "CREDIT",
                new BigDecimal("25.50"));
        assertEntry(reversal.getId(), "CUSTOMER-" + account.getId(), "DEBIT", new BigDecimal("25.50"));
        assertBalanced(reversalEntries);
    }

    @Test
    void depositReversalRejectsInsufficientFundsWithoutFinancialChanges() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "reversal-insufficient-deposit", account.getId(), new BigDecimal("50.00"));
        FinancialTransactionResponse withdrawal = transactionService.withdraw(
                "reversal-insufficient-withdrawal", account.getId(), new BigDecimal("120.00"));
        createdTransactionIds.addAll(List.of(deposit.getId(), withdrawal.getId()));
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        assertThrows(TransactionConflictException.class,
                () -> transactionService.reverse(deposit.getId()));

        assertEquals(new BigDecimal("30.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
        assertFalse(transactionRepository.existsByReversesId(deposit.getId()));
        assertDepositPosting(deposit.getId());
    }

    @Test
    void transferReversalRejectsWhenOriginalRecipientHasInsufficientFunds() {
        FinancialTransactionResponse transfer = transactionService.transfer(
                "reversal-insufficient-transfer", account.getId(), destinationAccount.getId(),
                new BigDecimal("25.50"));
        FinancialTransactionResponse withdrawal = transactionService.withdraw(
                "reversal-drain-recipient", destinationAccount.getId(), new BigDecimal("110.00"));
        createdTransactionIds.addAll(List.of(transfer.getId(), withdrawal.getId()));
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        assertThrows(TransactionConflictException.class,
                () -> transactionService.reverse(transfer.getId()));

        assertEquals(new BigDecimal("74.50"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(new BigDecimal("15.50"),
                accountRepository.findById(destinationAccount.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
        assertFalse(transactionRepository.existsByReversesId(transfer.getId()));
    }

    @Test
    void repeatedReversalReturnsConflictAndAppliesEffectsOnce() {
        FinancialTransactionResponse deposit = transactionService.deposit(
                "repeated-reversal-deposit", account.getId(), new BigDecimal("25.50"));
        FinancialTransactionResponse reversal = transactionService.reverse(deposit.getId());
        createdTransactionIds.addAll(List.of(deposit.getId(), reversal.getId()));
        long transactionCountAfterReversal = transactionRepository.count();
        long ledgerEntryCountAfterReversal = ledgerEntryRepository.count();

        assertThrows(TransactionConflictException.class,
                () -> transactionService.reverse(deposit.getId()));

        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
        assertEquals(transactionCountAfterReversal, transactionRepository.count());
        assertEquals(ledgerEntryCountAfterReversal, ledgerEntryRepository.count());
        assertEquals(1L, countReversalsFor(deposit.getId()));
        assertDepositPosting(deposit.getId());
    }

    @Test
    void reversalRejectsUnknownTransactionWithoutFinancialChanges() {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();

        assertThrows(TransactionNotFoundException.class,
                () -> transactionService.reverse(999999999L));

        assertEquals(transactionCountBefore, transactionRepository.count());
        assertEquals(ledgerEntryCountBefore, ledgerEntryRepository.count());
        assertEquals(new BigDecimal("100.00"),
                accountRepository.findById(account.getId()).orElseThrow().getBalance());
    }

    private long countReversalsFor(Long transactionId) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM financial_transactions WHERE reverses_transaction_id = ?
                """, Long.class, transactionId);
        return count == null ? 0 : count;
    }

    private void assertEntry(Long transactionId, String ledgerCode, String direction, BigDecimal amount) {
        String actualDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, ledgerCode);
        BigDecimal actualAmount = jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, ledgerCode);
        assertEquals(direction, actualDirection);
        assertEquals(amount, actualAmount);
    }

    private void assertDepositPosting(Long transactionId) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());

        String clearingDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, String.class, transactionId);
        assertEquals("DEBIT", clearingDirection);

        String customerDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + account.getId());
        assertEquals("CREDIT", customerDirection);

        assertBalanced(entries);
    }

    private void assertWithdrawalPosting(Long transactionId) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());

        String customerDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + account.getId());
        assertEquals("DEBIT", customerDirection);

        String clearingDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, String.class, transactionId);
        assertEquals("CREDIT", clearingDirection);

        assertBalanced(entries);
    }

    private void assertTransferPosting(Long transactionId, Long sourceAccountId,
                                       Long destinationAccountId, BigDecimal amount) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());

        String sourceDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + sourceAccountId);
        assertEquals("DEBIT", sourceDirection);
        BigDecimal sourceAmount = jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, "CUSTOMER-" + sourceAccountId);
        assertEquals(amount, sourceAmount);

        String destinationDirection = jdbcTemplate.queryForObject("""
                SELECT le.direction FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, String.class, transactionId, "CUSTOMER-" + destinationAccountId);
        assertEquals("CREDIT", destinationDirection);
        BigDecimal destinationAmount = jdbcTemplate.queryForObject("""
                SELECT le.amount FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = ?
                """, BigDecimal.class, transactionId, "CUSTOMER-" + destinationAccountId);
        assertEquals(amount, destinationAmount);

        Integer clearingEntries = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, Integer.class, transactionId);
        assertEquals(0, clearingEntries);

        assertBalanced(entries);
    }

    private void assertBalanced(List<LedgerEntry> entries) {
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
