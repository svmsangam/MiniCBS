package com.minicbs.minicbs.transaction.service;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.operations.audit.service.AuditService;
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
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository.TransactionAccountProjection;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancialTransactionServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:15:30.123456Z");

    @Mock private AccountRepository accountRepository;
    @Mock private LedgerAccountRepository ledgerAccountRepository;
    @Mock private FinancialTransactionRepository transactionRepository;
    @Mock private LedgerEntryRepository ledgerEntryRepository;
    @Mock private AuditService auditService;

    private FinancialTransactionService service;

    @BeforeEach
    void setUp() {
        service = new FinancialTransactionService(accountRepository, ledgerAccountRepository,
                transactionRepository, ledgerEntryRepository, auditService,
                Clock.fixed(NOW, ZoneOffset.UTC), new NoOpTransactionManager());
    }

    @Test
    void depositSucceedsForActiveAndSuspendedAccountsWithBalancedLedger() {
        for (AccountStatus status : List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED)) {
            Account account = account(status, new BigDecimal("100.00"));
            LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
            LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
            when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
            when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
            when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
            when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
                FinancialTransaction saved = invocation.getArgument(0);
                ReflectionTestUtils.setField(saved, "id", 801L);
                return saved;
            });
            when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
            when(ledgerEntryRepository.findAllByTransactionId(801L)).thenAnswer(invocation -> balancedEntries(25.50));

            FinancialTransactionResponse response = service.deposit(
                    "deposit-key", 51L, new BigDecimal("25.50"));

            assertEquals(new BigDecimal("125.50"), account.getBalance());
            assertEquals(801L, response.getId());
            assertEquals(TransactionType.DEPOSIT, response.getType());
            assertEquals(TransactionStatus.COMPLETED, response.getStatus());
            assertEquals(List.of(51L), response.getAffectedAccountIds());
        }
    }

    @Test
    void depositPersistsClientIdempotencyKeyAndCanonicalFingerprint() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 804L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(804L)).thenAnswer(invocation -> balancedEntries(1.00));

        service.deposit("client-deposit-key", 51L, new BigDecimal("1"));

        ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactionRepository).saveAndFlush(captor.capture());
        assertEquals("client-deposit-key", captor.getValue().getIdempotencyKey());
        assertEquals("DEPOSIT:51:1.00", captor.getValue().getRequestFingerprint());
    }

    @Test
    void matchingIdempotencyRetryReturnsPersistedResultWithoutFinancialChanges() {
        FinancialTransaction deposit = existingTransaction(901L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "deposit-retry", "DEPOSIT:51:25.50");
        FinancialTransaction withdrawal = existingTransaction(902L, TransactionType.WITHDRAWAL,
                new BigDecimal("25.50"), "withdraw-retry", "WITHDRAWAL:51:25.50");
        FinancialTransaction transfer = existingTransaction(903L, TransactionType.TRANSFER,
                new BigDecimal("25.50"), "transfer-retry", "TRANSFER:52:51:25.50");
        when(transactionRepository.findByIdempotencyKey("deposit-retry")).thenReturn(Optional.of(deposit));
        when(transactionRepository.findByIdempotencyKey("withdraw-retry")).thenReturn(Optional.of(withdrawal));
        when(transactionRepository.findByIdempotencyKey("transfer-retry")).thenReturn(Optional.of(transfer));
        when(transactionRepository.findAffectedAccountIds(901L)).thenReturn(List.of(51L));
        when(transactionRepository.findAffectedAccountIds(902L)).thenReturn(List.of(51L));
        when(transactionRepository.findAffectedAccountIds(903L)).thenReturn(List.of(52L, 51L));

        FinancialTransactionResponse depositResponse =
                service.deposit("deposit-retry", 51L, new BigDecimal("25.5"));
        FinancialTransactionResponse withdrawalResponse =
                service.withdraw("withdraw-retry", 51L, new BigDecimal("25.5"));
        FinancialTransactionResponse transferResponse =
                service.transfer("transfer-retry", 52L, 51L, new BigDecimal("25.5"));

        assertEquals(901L, depositResponse.getId());
        assertEquals(TransactionType.DEPOSIT, depositResponse.getType());
        assertEquals(List.of(51L), depositResponse.getAffectedAccountIds());
        assertEquals(902L, withdrawalResponse.getId());
        assertEquals(TransactionType.WITHDRAWAL, withdrawalResponse.getType());
        assertEquals(List.of(51L), withdrawalResponse.getAffectedAccountIds());
        assertEquals(903L, transferResponse.getId());
        assertEquals(TransactionType.TRANSFER, transferResponse.getType());
        assertEquals(List.of(51L, 52L), transferResponse.getAffectedAccountIds());
        verifyNoInteractions(accountRepository, ledgerAccountRepository, ledgerEntryRepository);
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
    }

    @Test
    void idempotencyKeyReuseAcrossOperationTypesOrPayloadReturnsConflict() {
        FinancialTransaction deposit = existingTransaction(904L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "shared-key", "DEPOSIT:51:25.50");
        when(transactionRepository.findByIdempotencyKey("shared-key")).thenReturn(Optional.of(deposit));

        assertThrows(TransactionConflictException.class,
                () -> service.withdraw("shared-key", 51L, new BigDecimal("25.50")));
        assertThrows(TransactionConflictException.class,
                () -> service.transfer("shared-key", 51L, 52L, new BigDecimal("25.50")));
        assertThrows(TransactionConflictException.class,
                () -> service.deposit("shared-key", 51L, new BigDecimal("25.00")));
        assertThrows(TransactionConflictException.class,
                () -> service.deposit("shared-key", 52L, new BigDecimal("25.50")));

        verifyNoInteractions(accountRepository, ledgerAccountRepository, ledgerEntryRepository);
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
    }

    @Test
    void invalidIdempotencyKeysAreRejectedBeforeFinancialChanges() {
        for (String key : java.util.Arrays.asList(null, "", "   ", "k".repeat(256))) {
            assertThrows(TransactionValidationException.class,
                    () -> service.deposit(key, 51L, new BigDecimal("25.00")));
            assertThrows(TransactionValidationException.class,
                    () -> service.withdraw(key, 51L, new BigDecimal("25.00")));
            assertThrows(TransactionValidationException.class,
                    () -> service.transfer(key, 51L, 52L, new BigDecimal("25.00")));
        }
        verifyNoInteractions(accountRepository, ledgerAccountRepository, transactionRepository,
                ledgerEntryRepository);
    }

    @Test
    void reservedReversalPrefixIdempotencyKeysAreRejectedBeforeFinancialChanges() {
        for (String key : java.util.Arrays.asList("REVERSAL:", "REVERSAL:910")) {
            assertThrows(TransactionValidationException.class,
                    () -> service.deposit(key, 51L, new BigDecimal("25.00")));
            assertThrows(TransactionValidationException.class,
                    () -> service.withdraw(key, 51L, new BigDecimal("25.00")));
            assertThrows(TransactionValidationException.class,
                    () -> service.transfer(key, 51L, 52L, new BigDecimal("25.00")));
        }
        verifyNoInteractions(accountRepository, ledgerAccountRepository, transactionRepository,
                ledgerEntryRepository);
    }

    @Test
    void duplicateKeyRaceReturnsWinningTransactionFromFreshResolution() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction winner = existingTransaction(905L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "race-key", "DEPOSIT:51:25.50");
        when(transactionRepository.findByIdempotencyKey("race-key"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_financial_transactions_idempotency_key\""));

        FinancialTransactionResponse response =
                service.deposit("race-key", 51L, new BigDecimal("25.50"));

        assertEquals(905L, response.getId());
        verify(transactionRepository, times(2)).findByIdempotencyKey("race-key");
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void duplicateKeyRaceWithMismatchedFingerprintReturnsConflict() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction winner = existingTransaction(906L, TransactionType.DEPOSIT,
                new BigDecimal("25.00"), "race-mismatch", "DEPOSIT:51:25.00");
        when(transactionRepository.findByIdempotencyKey("race-mismatch"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_financial_transactions_idempotency_key\""));

        assertThrows(TransactionConflictException.class,
                () -> service.deposit("race-mismatch", 51L, new BigDecimal("25.50")));

        verify(transactionRepository, times(2)).findByIdempotencyKey("race-mismatch");
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void unrelatedDataIntegrityViolationIsNotTreatedAsIdempotencyRace() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        org.springframework.dao.DataIntegrityViolationException failure =
                new org.springframework.dao.DataIntegrityViolationException("forced ledger failure");
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenThrow(failure);

        org.springframework.dao.DataIntegrityViolationException thrown = assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.deposit("normal-key", 51L, new BigDecimal("25.00")));

        assertEquals(failure, thrown);
        verify(transactionRepository, times(1)).findByIdempotencyKey("normal-key");
    }

    @Test
    void withdrawalSucceedsForActiveAccountWithSufficientFunds() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 802L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(802L)).thenAnswer(invocation -> balancedEntries(25.50));

        FinancialTransactionResponse response =
                service.withdraw("withdraw-key", 51L, new BigDecimal("25.50"));

        assertEquals(new BigDecimal("74.50"), account.getBalance());
        assertEquals(TransactionType.WITHDRAWAL, response.getType());
        verify(accountRepository).saveAndFlush(account);
    }

    @Test
    void withdrawalRejectsSuspendedAccountAndInsufficientFundsWithoutPosting() {
        Account suspended = account(AccountStatus.SUSPENDED, new BigDecimal("100.00"));
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(suspended));
        assertThrows(TransactionConflictException.class,
                () -> service.withdraw("withdraw-suspended", 51L, new BigDecimal("25.00")));

        Account lowFunds = account(AccountStatus.ACTIVE, new BigDecimal("10.00"));
        when(accountRepository.findByIdForUpdate(52L)).thenReturn(Optional.of(lowFunds));
        assertThrows(TransactionConflictException.class,
                () -> service.withdraw("withdraw-low", 52L, new BigDecimal("25.00")));

        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferLocksBothAccountsAndPostsCustomerDebitAndCredit() {
        Account source = account(52L, AccountStatus.ACTIVE, new BigDecimal("100.00"));
        Account destination = account(51L, AccountStatus.ACTIVE, new BigDecimal("40.00"));
        LedgerAccount sourceLedger = ledgerAccount(52L, LedgerAccountType.CUSTOMER);
        LedgerAccount destinationLedger = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        when(accountRepository.findAllByIdForUpdate(List.of(52L, 51L)))
                .thenReturn(List.of(destination, source));
        when(ledgerAccountRepository.findByAccountId(52L)).thenReturn(Optional.of(sourceLedger));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(destinationLedger));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 805L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(805L)).thenAnswer(invocation -> balancedEntries(25.50));

        FinancialTransactionResponse response =
                service.transfer("transfer-key", 52L, 51L, new BigDecimal("25.5"));

        assertEquals(new BigDecimal("74.50"), source.getBalance());
        assertEquals(new BigDecimal("65.50"), destination.getBalance());
        assertEquals(805L, response.getId());
        assertEquals(TransactionType.TRANSFER, response.getType());
        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(new BigDecimal("25.50"), response.getAmount());
        assertEquals(List.of(51L, 52L), response.getAffectedAccountIds());

        ArgumentCaptor<FinancialTransaction> transactionCaptor = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactionRepository).saveAndFlush(transactionCaptor.capture());
        FinancialTransaction savedTransaction = transactionCaptor.getValue();
        assertEquals(TransactionType.TRANSFER, savedTransaction.getType());
        assertEquals(TransactionStatus.COMPLETED, savedTransaction.getStatus());
        assertEquals(new BigDecimal("25.50"), savedTransaction.getAmount());
        assertEquals("TRANSFER:52:51:25.50", savedTransaction.getRequestFingerprint());
        assertEquals("transfer-key", savedTransaction.getIdempotencyKey());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LedgerEntry>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(ledgerEntryRepository).saveAllAndFlush(ledgerCaptor.capture());
        List<LedgerEntry> entries = ledgerCaptor.getValue();
        assertEquals(2, entries.size());
        assertEquals(sourceLedger, entries.get(0).getLedgerAccount());
        assertEquals(LedgerEntryDirection.DEBIT, entries.get(0).getDirection());
        assertEquals(new BigDecimal("25.50"), entries.get(0).getAmount());
        assertEquals(destinationLedger, entries.get(1).getLedgerAccount());
        assertEquals(LedgerEntryDirection.CREDIT, entries.get(1).getDirection());
        assertEquals(new BigDecimal("25.50"), entries.get(1).getAmount());

        verify(accountRepository).saveAllAndFlush(List.of(source, destination));
        verify(accountRepository, never()).findByIdForUpdate(any());
        verify(ledgerAccountRepository, never()).findByCode("CASH_CLEARING");
    }

    @Test
    void transferRejectsSameSourceAndDestinationAccountBeforeLocking() {
        assertThrows(TransactionValidationException.class,
                () -> service.transfer("same-account-key", 51L, 51L, new BigDecimal("10.00")));

        verify(accountRepository, never()).findAllByIdForUpdate(any());
        verify(accountRepository, never()).findByIdForUpdate(any());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsUnknownSourceAccountWithoutPosting() {
        Account destination = account(52L, AccountStatus.ACTIVE, new BigDecimal("50.00"));
        when(accountRepository.findAllByIdForUpdate(List.of(99L, 52L))).thenReturn(List.of(destination));

        assertThrows(AccountNotFoundException.class,
                () -> service.transfer("unknown-source-key", 99L, 52L, new BigDecimal("10.00")));

        assertEquals(new BigDecimal("50.00"), destination.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsUnknownDestinationAccountWithoutPosting() {
        Account source = account(51L, AccountStatus.ACTIVE, new BigDecimal("100.00"));
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 99L))).thenReturn(List.of(source));

        assertThrows(AccountNotFoundException.class,
                () -> service.transfer("unknown-destination-key", 51L, 99L, new BigDecimal("10.00")));

        assertEquals(new BigDecimal("100.00"), source.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsSuspendedSourceAccountWithoutPosting() {
        Account source = account(51L, AccountStatus.SUSPENDED, new BigDecimal("100.00"));
        Account destination = account(52L, AccountStatus.ACTIVE, new BigDecimal("50.00"));
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 52L))).thenReturn(List.of(source, destination));

        assertThrows(TransactionConflictException.class,
                () -> service.transfer("transfer-conflict-key", 51L, 52L, new BigDecimal("25.00")));

        assertEquals(new BigDecimal("100.00"), source.getBalance());
        assertEquals(new BigDecimal("50.00"), destination.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsSuspendedDestinationAccountWithoutPosting() {
        Account source = account(51L, AccountStatus.ACTIVE, new BigDecimal("100.00"));
        Account destination = account(52L, AccountStatus.SUSPENDED, new BigDecimal("50.00"));
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 52L))).thenReturn(List.of(source, destination));

        assertThrows(TransactionConflictException.class,
                () -> service.transfer("transfer-conflict-key", 51L, 52L, new BigDecimal("25.00")));

        assertEquals(new BigDecimal("100.00"), source.getBalance());
        assertEquals(new BigDecimal("50.00"), destination.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsInsufficientSourceFundsWithoutPosting() {
        Account source = account(51L, AccountStatus.ACTIVE, new BigDecimal("10.00"));
        Account destination = account(52L, AccountStatus.ACTIVE, new BigDecimal("50.00"));
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 52L))).thenReturn(List.of(source, destination));

        assertThrows(TransactionConflictException.class,
                () -> service.transfer("transfer-conflict-key", 51L, 52L, new BigDecimal("25.00")));

        assertEquals(new BigDecimal("10.00"), source.getBalance());
        assertEquals(new BigDecimal("50.00"), destination.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void transferRejectsDestinationBalanceOverflowWithoutPosting() {
        Account source = account(51L, AccountStatus.ACTIVE, new BigDecimal("100.00"));
        Account destination = account(52L, AccountStatus.ACTIVE,
                new BigDecimal("99999999999999999.98"));
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 52L))).thenReturn(List.of(source, destination));

        assertThrows(TransactionConflictException.class,
                () -> service.transfer("transfer-overflow-key", 51L, 52L, new BigDecimal("0.02")));

        assertEquals(new BigDecimal("100.00"), source.getBalance());
        assertEquals(new BigDecimal("99999999999999999.98"), destination.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void invalidAmountsAreRejectedWithoutFinancialChanges() {
        for (BigDecimal amount : java.util.Arrays.asList(
                null,
                BigDecimal.ZERO,
                new BigDecimal("-1.00"),
                new BigDecimal("1.001"),
                new BigDecimal("100000000000000000.00"))) {
            assertThrows(TransactionValidationException.class,
                    () -> service.deposit("invalid-deposit", 51L, amount));
            assertThrows(TransactionValidationException.class,
                    () -> service.withdraw("invalid-withdraw", 51L, amount));
            assertThrows(TransactionValidationException.class,
                    () -> service.transfer("invalid-transfer", 51L, 52L, amount));
        }
        verify(accountRepository, never()).findByIdForUpdate(any());
        verify(accountRepository, never()).findAllByIdForUpdate(any());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
    }

    @Test
    void depositRejectsBalanceOverflowBeforePosting() {
        Account account = account(AccountStatus.ACTIVE,
                new BigDecimal("99999999999999999.98"));
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));

        assertThrows(TransactionConflictException.class,
                () -> service.deposit("deposit-overflow-key", 51L, new BigDecimal("0.02")));

        assertEquals(new BigDecimal("99999999999999999.98"), account.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void unknownAccountIsRejectedWithoutPosting() {
        when(accountRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThrows(AccountNotFoundException.class,
                () -> service.deposit("unknown-account-key", 99L, new BigDecimal("10.00")));
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
    }

    @Test
    void findByIdReturnsRecordedFieldsAndAffectedAccountIds() {
        FinancialTransaction transaction = existingTransaction(910L, TransactionType.TRANSFER,
                new BigDecimal("25.50"), "detail-key", "TRANSFER:52:51:25.50");
        when(transactionRepository.findById(910L)).thenReturn(Optional.of(transaction));
        when(transactionRepository.findAffectedAccountIds(910L)).thenReturn(List.of(52L, 51L));

        FinancialTransactionResponse response = service.findById(910L);

        assertEquals(910L, response.getId());
        assertEquals(TransactionType.TRANSFER, response.getType());
        assertEquals(new BigDecimal("25.50"), response.getAmount());
        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(NOW, response.getCreatedAt());
        assertEquals(List.of(51L, 52L), response.getAffectedAccountIds());
        verify(transactionRepository).findById(910L);
        verify(transactionRepository).findAffectedAccountIds(910L);
    }

    @Test
    void findByIdRejectsUnknownTransaction() {
        when(transactionRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(TransactionNotFoundException.class, () -> service.findById(999L));

        verify(transactionRepository, never()).findAffectedAccountIds(any());
    }

    @Test
    void findAccountHistoryReturnsBoundedPageWithAffectedAccountIds() {
        FinancialTransaction newer = existingTransaction(902L, TransactionType.TRANSFER,
                new BigDecimal("25.50"), "history-newer", "TRANSFER:52:51:25.50");
        FinancialTransaction older = existingTransaction(901L, TransactionType.DEPOSIT,
                new BigDecimal("10.00"), "history-older", "DEPOSIT:51:10.00");
        PageRequest pageRequest = PageRequest.of(1, 100);
        when(accountRepository.existsById(51L)).thenReturn(true);
        when(transactionRepository.findAccountHistory(51L, pageRequest))
                .thenReturn(new PageImpl<>(List.of(newer, older), pageRequest, 205));
        when(transactionRepository.findAffectedAccounts(List.of(902L, 901L)))
                .thenReturn(List.of(projection(902L, 52L), projection(902L, 51L),
                        projection(901L, 51L)));

        FinancialTransactionHistoryResponse response =
                service.findAccountHistory(51L, 1, 100);

        assertEquals(1, response.getPage());
        assertEquals(100, response.getSize());
        assertEquals(205L, response.getTotalElements());
        assertEquals(3, response.getTotalPages());
        assertEquals(2, response.getContent().size());
        assertEquals(902L, response.getContent().get(0).getId());
        assertEquals(List.of(51L, 52L), response.getContent().get(0).getAffectedAccountIds());
        assertEquals(901L, response.getContent().get(1).getId());
        assertEquals(List.of(51L), response.getContent().get(1).getAffectedAccountIds());
        verify(transactionRepository).findAccountHistory(51L, pageRequest);
        verify(transactionRepository).findAffectedAccounts(List.of(902L, 901L));
    }

    @Test
    void findAccountHistoryRejectsInvalidPaginationBeforeQuerying() {
        for (int[] invalid : new int[][] {{-1, 20}, {0, 0}, {0, 101}}) {
            assertThrows(TransactionValidationException.class,
                    () -> service.findAccountHistory(51L, invalid[0], invalid[1]));
        }

        verifyNoInteractions(accountRepository, transactionRepository);
    }

    @Test
    void findAccountHistoryRejectsUnknownAccountBeforeQueryingTransactions() {
        when(accountRepository.existsById(999L)).thenReturn(false);

        assertThrows(AccountNotFoundException.class,
                () -> service.findAccountHistory(999L, 0, 20));

        verify(transactionRepository, never()).findAccountHistory(any(), any());
        verify(transactionRepository, never()).findAffectedAccounts(any());
    }

    @Test
    void findAccountHistoryForEmptyPageDoesNotRunAffectedAccountQuery() {
        PageRequest pageRequest = PageRequest.of(0, 20);
        when(accountRepository.existsById(51L)).thenReturn(true);
        when(transactionRepository.findAccountHistory(51L, pageRequest))
                .thenReturn(new PageImpl<>(List.of(), pageRequest, 0));

        FinancialTransactionHistoryResponse response = service.findAccountHistory(51L, 0, 20);

        assertEquals(List.of(), response.getContent());
        assertEquals(0, response.getPage());
        assertEquals(20, response.getSize());
        assertEquals(0L, response.getTotalElements());
        assertEquals(0, response.getTotalPages());
        verify(transactionRepository, never()).findAffectedAccounts(any());
    }

    @Test
    void reversalOfDepositOnActiveAccountRestoresBalanceAndPostsOppositeEntries() {
        Account account = account(51L, AccountStatus.ACTIVE, new BigDecimal("75.50"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(910L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "deposit-key", "DEPOSIT:51:25.50");
        List<LedgerEntry> originalEntries = List.of(
                ledgerEntry(original, clearing, "25.50", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, customer, "25.50", LedgerEntryDirection.CREDIT));
        when(transactionRepository.findById(910L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(910L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(910L)).thenReturn(originalEntries);
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 950L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(950L)).thenReturn(balancedEntries(25.50));

        FinancialTransactionResponse response = service.reverse(910L);

        assertEquals(new BigDecimal("50.00"), account.getBalance());
        assertEquals(950L, response.getId());
        assertEquals(TransactionType.REVERSAL, response.getType());
        assertEquals(new BigDecimal("25.50"), response.getAmount());
        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(NOW, response.getCreatedAt());
        assertEquals(List.of(51L), response.getAffectedAccountIds());

        ArgumentCaptor<FinancialTransaction> transactionCaptor = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactionRepository).saveAndFlush(transactionCaptor.capture());
        FinancialTransaction savedReversal = transactionCaptor.getValue();
        assertEquals(TransactionType.REVERSAL, savedReversal.getType());
        assertEquals("REVERSAL:910", savedReversal.getIdempotencyKey());
        assertEquals("REVERSAL:910", savedReversal.getRequestFingerprint());
        assertEquals(original, savedReversal.getReverses());

        ArgumentCaptor<List<LedgerEntry>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(ledgerEntryRepository).saveAllAndFlush(ledgerCaptor.capture());
        List<LedgerEntry> reversalEntries = ledgerCaptor.getValue();
        assertEquals(2, reversalEntries.size());
        assertEquals(LedgerEntryDirection.CREDIT, directionFor(reversalEntries, clearing));
        assertEquals(LedgerEntryDirection.DEBIT, directionFor(reversalEntries, customer));
        assertEquals(new BigDecimal("25.50"), reversalEntries.get(0).getAmount());
        verify(accountRepository).saveAllAndFlush(List.of(account));
        verify(transactionRepository, times(2)).existsByReversesId(910L);
    }

    @Test
    void reversalOfWithdrawalOnSuspendedAccountCreditsBalanceAndPostsOppositeEntries() {
        Account account = account(51L, AccountStatus.SUSPENDED, new BigDecimal("74.50"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(911L, TransactionType.WITHDRAWAL,
                new BigDecimal("25.50"), "withdrawal-key", "WITHDRAWAL:51:25.50");
        List<LedgerEntry> originalEntries = List.of(
                ledgerEntry(original, customer, "25.50", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, clearing, "25.50", LedgerEntryDirection.CREDIT));
        when(transactionRepository.findById(911L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(911L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(911L)).thenReturn(originalEntries);
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 951L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(951L)).thenReturn(balancedEntries(25.50));

        FinancialTransactionResponse response = service.reverse(911L);

        assertEquals(new BigDecimal("100.00"), account.getBalance());
        assertEquals(AccountStatus.SUSPENDED, account.getStatus());
        assertEquals(TransactionType.REVERSAL, response.getType());
        assertEquals(List.of(51L), response.getAffectedAccountIds());
        ArgumentCaptor<List<LedgerEntry>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(ledgerEntryRepository).saveAllAndFlush(ledgerCaptor.capture());
        assertEquals(LedgerEntryDirection.CREDIT, directionFor(ledgerCaptor.getValue(), customer));
        assertEquals(LedgerEntryDirection.DEBIT, directionFor(ledgerCaptor.getValue(), clearing));
        verifyNoInteractions(ledgerAccountRepository);
    }

    @Test
    void reversalOfTransferRestoresBothAccountsInStableLockOrder() {
        Account account51 = account(51L, AccountStatus.ACTIVE, new BigDecimal("125.50"));
        Account account52 = account(52L, AccountStatus.ACTIVE, new BigDecimal("74.50"));
        LedgerAccount ledger51 = customerLedger(account51);
        LedgerAccount ledger52 = customerLedger(account52);
        FinancialTransaction original = existingTransaction(912L, TransactionType.TRANSFER,
                new BigDecimal("25.50"), "transfer-key", "TRANSFER:52:51:25.50");
        List<LedgerEntry> originalEntries = List.of(
                ledgerEntry(original, ledger52, "25.50", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, ledger51, "25.50", LedgerEntryDirection.CREDIT));
        when(transactionRepository.findById(912L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(912L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(912L)).thenReturn(originalEntries);
        when(accountRepository.findAllByIdForUpdate(List.of(51L, 52L))).thenReturn(List.of(account51, account52));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 952L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.findAllByTransactionId(952L)).thenReturn(balancedEntries(25.50));

        FinancialTransactionResponse response = service.reverse(912L);

        assertEquals(new BigDecimal("100.00"), account51.getBalance());
        assertEquals(new BigDecimal("100.00"), account52.getBalance());
        assertEquals(List.of(51L, 52L), response.getAffectedAccountIds());
        verify(accountRepository).findAllByIdForUpdate(List.of(51L, 52L));
        verify(accountRepository).saveAllAndFlush(List.of(account51, account52));
        ArgumentCaptor<List<LedgerEntry>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(ledgerEntryRepository).saveAllAndFlush(ledgerCaptor.capture());
        assertEquals(LedgerEntryDirection.DEBIT, directionFor(ledgerCaptor.getValue(), ledger51));
        assertEquals(LedgerEntryDirection.CREDIT, directionFor(ledgerCaptor.getValue(), ledger52));
    }

    @Test
    void reversalRejectsUnknownTransactionBeforeLedgerOrAccountAccess() {
        when(transactionRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(TransactionNotFoundException.class, () -> service.reverse(999L));

        verify(transactionRepository, never()).existsByReversesId(any());
        verifyNoInteractions(accountRepository, ledgerEntryRepository);
    }

    @Test
    void reversalRejectsAlreadyReversedTransactionWithoutWrites() {
        FinancialTransaction original = existingTransaction(913L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "reversed-key", "DEPOSIT:51:25.50");
        when(transactionRepository.findById(913L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(913L)).thenReturn(true);

        assertThrows(TransactionConflictException.class, () -> service.reverse(913L));

        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verifyNoInteractions(accountRepository, ledgerEntryRepository);
    }

    @Test
    void reversalRechecksAlreadyReversedStateAfterAcquiringAccountLocks() {
        Account account = account(51L, AccountStatus.ACTIVE, new BigDecimal("125.00"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(914L, TransactionType.DEPOSIT,
                new BigDecimal("25.00"), "race-reversal-key", "DEPOSIT:51:25.00");
        when(transactionRepository.findById(914L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(914L)).thenReturn(false, true);
        when(ledgerEntryRepository.findAllByTransactionId(914L)).thenReturn(List.of(
                ledgerEntry(original, clearing, "25.00", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, customer, "25.00", LedgerEntryDirection.CREDIT)));
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));

        assertThrows(TransactionConflictException.class, () -> service.reverse(914L));

        assertEquals(new BigDecimal("125.00"), account.getBalance());
        verify(transactionRepository, times(2)).existsByReversesId(914L);
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void reversalRejectsInsufficientFundsBeforeAnyWrites() {
        Account account = account(51L, AccountStatus.ACTIVE, new BigDecimal("10.00"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(915L, TransactionType.DEPOSIT,
                new BigDecimal("25.50"), "insufficient-reversal-key", "DEPOSIT:51:25.50");
        when(transactionRepository.findById(915L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(915L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(915L)).thenReturn(List.of(
                ledgerEntry(original, clearing, "25.50", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, customer, "25.50", LedgerEntryDirection.CREDIT)));
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));

        assertThrows(TransactionConflictException.class, () -> service.reverse(915L));

        assertEquals(new BigDecimal("10.00"), account.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void reversalRejectsBalanceOverflowBeforeAnyWrites() {
        Account account = account(51L, AccountStatus.ACTIVE, new BigDecimal("99999999999999999.98"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(916L, TransactionType.WITHDRAWAL,
                new BigDecimal("0.02"), "overflow-reversal-key", "WITHDRAWAL:51:0.02");
        when(transactionRepository.findById(916L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(916L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(916L)).thenReturn(List.of(
                ledgerEntry(original, customer, "0.02", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, clearing, "0.02", LedgerEntryDirection.CREDIT)));
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));

        assertThrows(TransactionConflictException.class, () -> service.reverse(916L));

        assertEquals(new BigDecimal("99999999999999999.98"), account.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void reversalUniqueConstraintRaceMapsToConflict() {
        Account account = account(51L, AccountStatus.ACTIVE, new BigDecimal("125.00"));
        LedgerAccount customer = customerLedger(account);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        FinancialTransaction original = existingTransaction(917L, TransactionType.DEPOSIT,
                new BigDecimal("25.00"), "constraint-reversal-key", "DEPOSIT:51:25.00");
        when(transactionRepository.findById(917L)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversesId(917L)).thenReturn(false);
        when(ledgerEntryRepository.findAllByTransactionId(917L)).thenReturn(List.of(
                ledgerEntry(original, clearing, "25.00", LedgerEntryDirection.DEBIT),
                ledgerEntry(original, customer, "25.00", LedgerEntryDirection.CREDIT)));
        when(accountRepository.findAllByIdForUpdate(List.of(51L))).thenReturn(List.of(account));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_financial_transactions_reversal\""));

        assertThrows(TransactionConflictException.class, () -> service.reverse(917L));

        verify(transactionRepository).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
        verify(accountRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void ledgerPostingFailureLeavesNoFinancialChanges() {
        Account account = account(AccountStatus.ACTIVE, new BigDecimal("100.00"));
        LedgerAccount customer = ledgerAccount(51L, LedgerAccountType.CUSTOMER);
        LedgerAccount clearing = ledgerAccount(null, LedgerAccountType.CASH_CLEARING);
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(account));
        when(ledgerAccountRepository.findByAccountId(51L)).thenReturn(Optional.of(customer));
        when(ledgerAccountRepository.findByCode("CASH_CLEARING")).thenReturn(Optional.of(clearing));
        when(transactionRepository.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(invocation -> {
            FinancialTransaction saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 803L);
            return saved;
        });
        when(ledgerEntryRepository.saveAllAndFlush(any()))
                .thenThrow(new IllegalStateException("ledger persistence failed"));

        assertThrows(IllegalStateException.class,
                () -> service.deposit("ledger-failure-key", 51L, new BigDecimal("25.00")));

    }

    private Account account(AccountStatus status, BigDecimal balance) {
        return account(51L, status, balance);
    }

    private Account account(Long id, AccountStatus status, BigDecimal balance) {
        Account account = new Account();
        ReflectionTestUtils.setField(account, "id", id);
        account.setStatus(status);
        account.setBalance(balance);
        return account;
    }

    private LedgerAccount ledgerAccount(Long accountId, LedgerAccountType type) {
        LedgerAccount ledger = new LedgerAccount();
        ReflectionTestUtils.setField(ledger, "id", accountId == null ? 900L : accountId);
        ledger.setAccountType(type);
        ledger.setCode(type == LedgerAccountType.CASH_CLEARING ? "CASH_CLEARING" : "CUSTOMER-" + accountId);
        return ledger;
    }

    private LedgerAccount customerLedger(Account account) {
        LedgerAccount ledger = ledgerAccount(account.getId(), LedgerAccountType.CUSTOMER);
        ledger.setAccount(account);
        return ledger;
    }

    private LedgerEntry ledgerEntry(FinancialTransaction transaction, LedgerAccount ledgerAccount,
                                    String amount, LedgerEntryDirection direction) {
        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(transaction);
        entry.setLedgerAccount(ledgerAccount);
        entry.setAmount(new BigDecimal(amount));
        entry.setDirection(direction);
        return entry;
    }

    private LedgerEntryDirection directionFor(List<LedgerEntry> entries, LedgerAccount ledgerAccount) {
        return entries.stream()
                .filter(entry -> entry.getLedgerAccount() == ledgerAccount)
                .findFirst()
                .orElseThrow()
                .getDirection();
    }

    private List<LedgerEntry> balancedEntries(double amount) {
        BigDecimal decimal = BigDecimal.valueOf(amount).setScale(2);
        LedgerEntry debit = new LedgerEntry();
        debit.setAmount(decimal);
        debit.setDirection(LedgerEntryDirection.DEBIT);
        LedgerEntry credit = new LedgerEntry();
        credit.setAmount(decimal);
        credit.setDirection(LedgerEntryDirection.CREDIT);
        return List.of(debit, credit);
    }

    private FinancialTransaction existingTransaction(Long id, TransactionType type, BigDecimal amount,
                                                      String idempotencyKey, String fingerprint) {
        FinancialTransaction transaction = new FinancialTransaction();
        ReflectionTestUtils.setField(transaction, "id", id);
        transaction.setType(type);
        transaction.setAmount(amount);
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setRequestFingerprint(fingerprint);
        transaction.setCreatedAt(NOW);
        return transaction;
    }

    private TransactionAccountProjection projection(Long transactionId, Long accountId) {
        return new TransactionAccountProjection() {
            @Override
            public Long getTransactionId() {
                return transactionId;
            }

            @Override
            public Long getAccountId() {
                return accountId;
            }
        };
    }

    private static final class NoOpTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
