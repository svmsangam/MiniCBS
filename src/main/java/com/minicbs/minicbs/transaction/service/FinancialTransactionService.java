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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FinancialTransactionService {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.99");
    private static final String CLEARING_CODE = "CASH_CLEARING";

    private final AccountRepository accountRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final FinancialTransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    public FinancialTransactionService(AccountRepository accountRepository,
                                       LedgerAccountRepository ledgerAccountRepository,
                                       FinancialTransactionRepository transactionRepository,
                                       LedgerEntryRepository ledgerEntryRepository,
                                       Clock clock) {
        this.accountRepository = accountRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    @Transactional
    public FinancialTransactionResponse deposit(Long accountId, BigDecimal amount) {
        BigDecimal normalizedAmount = validateAmount(amount);
        Account account = lockAccount(accountId);
        if (account.getStatus() != AccountStatus.ACTIVE
                && account.getStatus() != AccountStatus.SUSPENDED) {
            throw new TransactionConflictException("The account status does not permit a deposit.");
        }

        BigDecimal resultingBalance = account.getBalance().add(normalizedAmount);
        if (resultingBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new TransactionConflictException("Deposit would exceed NUMERIC(19,2) balance precision.");
        }

        LedgerAccount customerLedger = ledgerAccountRepository.findByAccountId(accountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Customer ledger account is missing for account " + accountId));
        LedgerAccount clearingLedger = findClearingLedger();

        account.setBalance(resultingBalance);
        account.setUpdatedAt(currentTimestamp());

        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(TransactionType.DEPOSIT);
        transaction.setAmount(normalizedAmount);
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey("DEPOSIT-INTERNAL-" + accountId + "-" + UUID.randomUUID());
        transaction.setRequestFingerprint("DEPOSIT:" + accountId + ":" + normalizedAmount);
        transaction.setCreatedAt(currentTimestamp());
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry clearingDebit = ledgerEntry(savedTransaction, clearingLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry customerCredit = ledgerEntry(savedTransaction, customerLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(java.util.List.of(clearingDebit, customerCredit));

        accountRepository.saveAndFlush(account);
        verifyBalanced(savedTransaction);
        return new FinancialTransactionResponse(savedTransaction);
    }

    @Transactional
    public FinancialTransactionResponse withdraw(Long accountId, BigDecimal amount) {
        BigDecimal normalizedAmount = validateAmount(amount);
        Account account = lockAccount(accountId);
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new TransactionConflictException("A withdrawal requires an active account.");
        }
        if (account.getBalance().compareTo(normalizedAmount) < 0) {
            throw new TransactionConflictException("Insufficient funds for withdrawal.");
        }

        LedgerAccount customerLedger = ledgerAccountRepository.findByAccountId(accountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Customer ledger account is missing for account " + accountId));
        LedgerAccount clearingLedger = findClearingLedger();

        account.setBalance(account.getBalance().subtract(normalizedAmount));
        account.setUpdatedAt(currentTimestamp());

        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(TransactionType.WITHDRAWAL);
        transaction.setAmount(normalizedAmount);
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey("WITHDRAWAL-INTERNAL-" + accountId + "-" + UUID.randomUUID());
        transaction.setRequestFingerprint("WITHDRAWAL:" + accountId + ":" + normalizedAmount);
        transaction.setCreatedAt(currentTimestamp());
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry customerDebit = ledgerEntry(savedTransaction, customerLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry clearingCredit = ledgerEntry(savedTransaction, clearingLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(java.util.List.of(customerDebit, clearingCredit));

        accountRepository.saveAndFlush(account);
        verifyBalanced(savedTransaction);
        return new FinancialTransactionResponse(savedTransaction);
    }

    @Transactional
    public FinancialTransactionResponse transfer(Long sourceAccountId, Long destinationAccountId, BigDecimal amount) {
        BigDecimal normalizedAmount = validateAmount(amount);
        if (Objects.equals(sourceAccountId, destinationAccountId)) {
            throw new TransactionValidationException("Source and destination accounts must be different.");
        }

        List<Account> lockedAccounts = accountRepository.findAllByIdForUpdate(
                List.of(sourceAccountId, destinationAccountId));
        Map<Long, Account> accountsById = lockedAccounts.stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        Account sourceAccount = accountsById.get(sourceAccountId);
        if (sourceAccount == null) {
            throw new AccountNotFoundException(sourceAccountId);
        }
        Account destinationAccount = accountsById.get(destinationAccountId);
        if (destinationAccount == null) {
            throw new AccountNotFoundException(destinationAccountId);
        }

        if (sourceAccount.getStatus() != AccountStatus.ACTIVE
                || destinationAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new TransactionConflictException("A transfer requires active source and destination accounts.");
        }
        if (sourceAccount.getBalance().compareTo(normalizedAmount) < 0) {
            throw new TransactionConflictException("Insufficient funds for transfer.");
        }

        BigDecimal destinationBalance = destinationAccount.getBalance().add(normalizedAmount);
        if (destinationBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new TransactionConflictException(
                    "Transfer would exceed NUMERIC(19,2) destination balance precision.");
        }

        LedgerAccount sourceLedger = ledgerAccountRepository.findByAccountId(sourceAccountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Customer ledger account is missing for account " + sourceAccountId));
        LedgerAccount destinationLedger = ledgerAccountRepository.findByAccountId(destinationAccountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Customer ledger account is missing for account " + destinationAccountId));

        Instant timestamp = currentTimestamp();
        sourceAccount.setBalance(sourceAccount.getBalance().subtract(normalizedAmount));
        sourceAccount.setUpdatedAt(timestamp);
        destinationAccount.setBalance(destinationBalance);
        destinationAccount.setUpdatedAt(timestamp);

        FinancialTransaction transaction = new FinancialTransaction();
        transaction.setType(TransactionType.TRANSFER);
        transaction.setAmount(normalizedAmount);
        transaction.setStatus(TransactionStatus.COMPLETED);
        transaction.setIdempotencyKey("TRANSFER-INTERNAL-" + sourceAccountId + "-" + UUID.randomUUID());
        transaction.setRequestFingerprint(
                "TRANSFER:" + sourceAccountId + ":" + destinationAccountId + ":" + normalizedAmount);
        transaction.setCreatedAt(timestamp);
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry sourceDebit = ledgerEntry(savedTransaction, sourceLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry destinationCredit = ledgerEntry(savedTransaction, destinationLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(List.of(sourceDebit, destinationCredit));

        accountRepository.saveAllAndFlush(List.of(sourceAccount, destinationAccount));
        verifyBalanced(savedTransaction);
        return new FinancialTransactionResponse(savedTransaction);
    }

    private Account lockAccount(Long accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private LedgerAccount findClearingLedger() {
        return ledgerAccountRepository.findByCode(CLEARING_CODE)
                .filter(ledger -> ledger.getAccountType() == LedgerAccountType.CASH_CLEARING)
                .orElseThrow(() -> new IllegalStateException("Cash clearing ledger account is missing."));
    }

    private LedgerEntry ledgerEntry(FinancialTransaction transaction, LedgerAccount ledgerAccount,
                                   BigDecimal amount, LedgerEntryDirection direction) {
        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(transaction);
        entry.setLedgerAccount(ledgerAccount);
        entry.setAmount(amount);
        entry.setDirection(direction);
        return entry;
    }

    private void verifyBalanced(FinancialTransaction transaction) {
        BigDecimal debits = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (LedgerEntry entry : ledgerEntryRepository.findAllByTransactionId(transaction.getId())) {
            if (entry.getDirection() == LedgerEntryDirection.DEBIT) {
                debits = debits.add(entry.getAmount());
            } else if (entry.getDirection() == LedgerEntryDirection.CREDIT) {
                credits = credits.add(entry.getAmount());
            }
        }
        if (debits.compareTo(credits) != 0) {
            throw new IllegalStateException("Ledger entries are not balanced for transaction " + transaction.getId());
        }
    }

    private BigDecimal validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new TransactionValidationException("Amount must be strictly positive.");
        }
        if (amount.scale() > 2) {
            throw new TransactionValidationException("Amount must have at most two fractional digits.");
        }
        if (amount.precision() > 19 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new TransactionValidationException("Amount exceeds NUMERIC(19,2) precision.");
        }
        return amount.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    private Instant currentTimestamp() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
