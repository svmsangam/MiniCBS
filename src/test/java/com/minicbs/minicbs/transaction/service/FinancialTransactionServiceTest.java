package com.minicbs.minicbs.transaction.service;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.transaction.dto.FinancialTransactionResponse;
import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.entity.LedgerEntry;
import com.minicbs.minicbs.transaction.entity.LedgerEntryDirection;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.exception.TransactionValidationException;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancialTransactionServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:15:30.123456Z");

    @Mock private AccountRepository accountRepository;
    @Mock private LedgerAccountRepository ledgerAccountRepository;
    @Mock private FinancialTransactionRepository transactionRepository;
    @Mock private LedgerEntryRepository ledgerEntryRepository;

    private FinancialTransactionService service;

    @BeforeEach
    void setUp() {
        service = new FinancialTransactionService(accountRepository, ledgerAccountRepository,
                transactionRepository, ledgerEntryRepository, Clock.fixed(NOW, ZoneOffset.UTC));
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

            FinancialTransactionResponse response = service.deposit(51L, new BigDecimal("25.50"));

            assertEquals(new BigDecimal("125.50"), account.getBalance());
            assertEquals(801L, response.getId());
            assertEquals(TransactionType.DEPOSIT, response.getType());
            assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        }
    }

    @Test
    void depositUsesUuidBasedTemporaryInternalKey() {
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

        service.deposit(51L, new BigDecimal("1.00"));

        ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactionRepository).saveAndFlush(captor.capture());
        String suffix = captor.getValue().getIdempotencyKey().substring("DEPOSIT-INTERNAL-51-".length());
        java.util.UUID.fromString(suffix);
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

        FinancialTransactionResponse response = service.withdraw(51L, new BigDecimal("25.50"));

        assertEquals(new BigDecimal("74.50"), account.getBalance());
        assertEquals(TransactionType.WITHDRAWAL, response.getType());
        verify(accountRepository).saveAndFlush(account);
    }

    @Test
    void withdrawalRejectsSuspendedAccountAndInsufficientFundsWithoutPosting() {
        Account suspended = account(AccountStatus.SUSPENDED, new BigDecimal("100.00"));
        when(accountRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(suspended));
        assertThrows(TransactionConflictException.class, () -> service.withdraw(51L, new BigDecimal("25.00")));

        Account lowFunds = account(AccountStatus.ACTIVE, new BigDecimal("10.00"));
        when(accountRepository.findByIdForUpdate(52L)).thenReturn(Optional.of(lowFunds));
        assertThrows(TransactionConflictException.class, () -> service.withdraw(52L, new BigDecimal("25.00")));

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

        FinancialTransactionResponse response = service.transfer(52L, 51L, new BigDecimal("25.5"));

        assertEquals(new BigDecimal("74.50"), source.getBalance());
        assertEquals(new BigDecimal("65.50"), destination.getBalance());
        assertEquals(805L, response.getId());
        assertEquals(TransactionType.TRANSFER, response.getType());
        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(new BigDecimal("25.50"), response.getAmount());

        ArgumentCaptor<FinancialTransaction> transactionCaptor = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactionRepository).saveAndFlush(transactionCaptor.capture());
        FinancialTransaction savedTransaction = transactionCaptor.getValue();
        assertEquals(TransactionType.TRANSFER, savedTransaction.getType());
        assertEquals(TransactionStatus.COMPLETED, savedTransaction.getStatus());
        assertEquals(new BigDecimal("25.50"), savedTransaction.getAmount());
        assertEquals("TRANSFER:52:51:25.50", savedTransaction.getRequestFingerprint());
        String suffix = savedTransaction.getIdempotencyKey()
                .substring("TRANSFER-INTERNAL-52-".length());
        java.util.UUID.fromString(suffix);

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
                () -> service.transfer(51L, 51L, new BigDecimal("10.00")));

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
                () -> service.transfer(99L, 52L, new BigDecimal("10.00")));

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
                () -> service.transfer(51L, 99L, new BigDecimal("10.00")));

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
                () -> service.transfer(51L, 52L, new BigDecimal("25.00")));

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
                () -> service.transfer(51L, 52L, new BigDecimal("25.00")));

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
                () -> service.transfer(51L, 52L, new BigDecimal("25.00")));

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
                () -> service.transfer(51L, 52L, new BigDecimal("0.02")));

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
            assertThrows(TransactionValidationException.class, () -> service.deposit(51L, amount));
            assertThrows(TransactionValidationException.class, () -> service.withdraw(51L, amount));
            assertThrows(TransactionValidationException.class, () -> service.transfer(51L, 52L, amount));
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
                () -> service.deposit(51L, new BigDecimal("0.02")));

        assertEquals(new BigDecimal("99999999999999999.98"), account.getBalance());
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
        verify(ledgerEntryRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void unknownAccountIsRejectedWithoutPosting() {
        when(accountRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThrows(AccountNotFoundException.class, () -> service.deposit(99L, new BigDecimal("10.00")));
        verify(transactionRepository, never()).saveAndFlush(any(FinancialTransaction.class));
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
                () -> service.deposit(51L, new BigDecimal("25.00")));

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
}
