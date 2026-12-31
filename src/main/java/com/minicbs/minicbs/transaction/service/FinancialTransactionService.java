package com.minicbs.minicbs.transaction.service;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.service.AuditService;
import com.minicbs.minicbs.operations.logging.OperationLog;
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
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Slf4j
@Service
public class FinancialTransactionService {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.99");
    private static final String CLEARING_CODE = "CASH_CLEARING";
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;
    private static final int MAX_HISTORY_PAGE_SIZE = 100;
    private static final String REVERSAL_IDEMPOTENCY_PREFIX = "REVERSAL:";
    private static final String IDEMPOTENCY_KEY_CONSTRAINT =
            "uq_financial_transactions_idempotency_key";
    private static final String REVERSAL_UNIQUE_CONSTRAINT =
            "uq_financial_transactions_reversal";
    private static final String IDEMPOTENCY_MISMATCH_MESSAGE =
            "Idempotency key has already been used for a different request.";

    private final AccountRepository accountRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final FinancialTransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AuditService auditService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate idempotencyResolutionTemplate;

    public FinancialTransactionService(AccountRepository accountRepository,
                                       LedgerAccountRepository ledgerAccountRepository,
                                       FinancialTransactionRepository transactionRepository,
                                       LedgerEntryRepository ledgerEntryRepository,
                                       AuditService auditService,
                                       Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.accountRepository = accountRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditService = auditService;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.idempotencyResolutionTemplate = new TransactionTemplate(transactionManager);
        this.idempotencyResolutionTemplate.setReadOnly(true);
        this.idempotencyResolutionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public FinancialTransactionResponse deposit(String idempotencyKey, Long accountId, BigDecimal amount) {
        OperationLog.debug(log, "financial.deposit", "started", "accountId=" + accountId);
        try {
            String validatedKey = validateIdempotencyKey(idempotencyKey);
            BigDecimal normalizedAmount = validateAmount(amount);
            String fingerprint = TransactionType.DEPOSIT.name() + ":" + accountId + ":" + normalizedAmount;
            return executeIdempotently(validatedKey, fingerprint, "financial.deposit",
                    () -> depositInternal(accountId, normalizedAmount, validatedKey, fingerprint));
        } catch (TransactionValidationException | TransactionConflictException
                 | AccountNotFoundException exception) {
            OperationLog.warn(log, "financial.deposit", "rejected",
                    "accountId=" + accountId + " reason=" + rejectionReason(exception));
            throw exception;
        }
    }

    private FinancialTransactionResponse depositInternal(Long accountId, BigDecimal normalizedAmount,
                                                         String idempotencyKey, String fingerprint) {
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
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setRequestFingerprint(fingerprint);
        transaction.setCreatedAt(currentTimestamp());
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry clearingDebit = ledgerEntry(savedTransaction, clearingLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry customerCredit = ledgerEntry(savedTransaction, customerLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(java.util.List.of(clearingDebit, customerCredit));

        accountRepository.saveAndFlush(account);
        verifyBalanced(savedTransaction);
        auditService.record(AuditEventType.DEPOSIT_COMPLETED,
                AuditEntityType.FINANCIAL_TRANSACTION, savedTransaction.getId());
        OperationLog.infoAfterCommit(log, "financial.deposit", "committed",
                "transactionId=" + savedTransaction.getId() + " accountId=" + accountId);
        return new FinancialTransactionResponse(savedTransaction, List.of(accountId));
    }

    public FinancialTransactionResponse withdraw(String idempotencyKey, Long accountId, BigDecimal amount) {
        OperationLog.debug(log, "financial.withdraw", "started", "accountId=" + accountId);
        try {
            String validatedKey = validateIdempotencyKey(idempotencyKey);
            BigDecimal normalizedAmount = validateAmount(amount);
            String fingerprint = TransactionType.WITHDRAWAL.name() + ":" + accountId + ":" + normalizedAmount;
            return executeIdempotently(validatedKey, fingerprint, "financial.withdraw",
                    () -> withdrawInternal(accountId, normalizedAmount, validatedKey, fingerprint));
        } catch (TransactionValidationException | TransactionConflictException
                 | AccountNotFoundException exception) {
            OperationLog.warn(log, "financial.withdraw", "rejected",
                    "accountId=" + accountId + " reason=" + rejectionReason(exception));
            throw exception;
        }
    }

    private FinancialTransactionResponse withdrawInternal(Long accountId, BigDecimal normalizedAmount,
                                                          String idempotencyKey, String fingerprint) {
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
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setRequestFingerprint(fingerprint);
        transaction.setCreatedAt(currentTimestamp());
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry customerDebit = ledgerEntry(savedTransaction, customerLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry clearingCredit = ledgerEntry(savedTransaction, clearingLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(java.util.List.of(customerDebit, clearingCredit));

        accountRepository.saveAndFlush(account);
        verifyBalanced(savedTransaction);
        auditService.record(AuditEventType.WITHDRAWAL_COMPLETED,
                AuditEntityType.FINANCIAL_TRANSACTION, savedTransaction.getId());
        OperationLog.infoAfterCommit(log, "financial.withdraw", "committed",
                "transactionId=" + savedTransaction.getId() + " accountId=" + accountId);
        return new FinancialTransactionResponse(savedTransaction, List.of(accountId));
    }

    public FinancialTransactionResponse transfer(String idempotencyKey, Long sourceAccountId,
                                                 Long destinationAccountId, BigDecimal amount) {
        OperationLog.debug(log, "financial.transfer", "started",
                "sourceAccountId=" + sourceAccountId + " destinationAccountId=" + destinationAccountId);
        try {
            String validatedKey = validateIdempotencyKey(idempotencyKey);
            BigDecimal normalizedAmount = validateAmount(amount);
            if (Objects.equals(sourceAccountId, destinationAccountId)) {
                throw new TransactionValidationException("Source and destination accounts must be different.");
            }
            String fingerprint = TransactionType.TRANSFER.name() + ":" + sourceAccountId + ":"
                    + destinationAccountId + ":" + normalizedAmount;
            return executeIdempotently(validatedKey, fingerprint, "financial.transfer",
                    () -> transferInternal(sourceAccountId, destinationAccountId, normalizedAmount,
                            validatedKey, fingerprint));
        } catch (TransactionValidationException | TransactionConflictException
                 | AccountNotFoundException exception) {
            OperationLog.warn(log, "financial.transfer", "rejected",
                    "sourceAccountId=" + sourceAccountId + " destinationAccountId=" + destinationAccountId
                            + " reason=" + rejectionReason(exception));
            throw exception;
        }
    }

    private FinancialTransactionResponse transferInternal(Long sourceAccountId, Long destinationAccountId,
                                                          BigDecimal normalizedAmount, String idempotencyKey,
                                                          String fingerprint) {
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
        transaction.setIdempotencyKey(idempotencyKey);
        transaction.setRequestFingerprint(fingerprint);
        transaction.setCreatedAt(timestamp);
        FinancialTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);

        LedgerEntry sourceDebit = ledgerEntry(savedTransaction, sourceLedger,
                normalizedAmount, LedgerEntryDirection.DEBIT);
        LedgerEntry destinationCredit = ledgerEntry(savedTransaction, destinationLedger,
                normalizedAmount, LedgerEntryDirection.CREDIT);
        ledgerEntryRepository.saveAllAndFlush(List.of(sourceDebit, destinationCredit));

        accountRepository.saveAllAndFlush(List.of(sourceAccount, destinationAccount));
        verifyBalanced(savedTransaction);
        auditService.record(AuditEventType.TRANSFER_COMPLETED,
                AuditEntityType.FINANCIAL_TRANSACTION, savedTransaction.getId());
        OperationLog.infoAfterCommit(log, "financial.transfer", "committed",
                "transactionId=" + savedTransaction.getId() + " sourceAccountId=" + sourceAccountId
                        + " destinationAccountId=" + destinationAccountId);
        return new FinancialTransactionResponse(savedTransaction,
                List.of(sourceAccountId, destinationAccountId));
    }

    public FinancialTransactionResponse reverse(Long transactionId) {
        OperationLog.debug(log, "financial.reverse", "started", "transactionId=" + transactionId);
        try {
            FinancialTransactionResponse response;
            try {
                response = transactionTemplate.execute(status -> reverseInternal(transactionId));
            } catch (DataIntegrityViolationException exception) {
                if (isConstraintViolation(exception, REVERSAL_UNIQUE_CONSTRAINT)) {
                    throw new TransactionConflictException(alreadyReversedMessage(transactionId));
                }
                throw exception;
            }
            return Objects.requireNonNull(response, "Financial transaction reversal returned no response.");
        } catch (TransactionNotFoundException | TransactionConflictException
                 | AccountNotFoundException exception) {
            OperationLog.warn(log, "financial.reverse", "rejected",
                    "transactionId=" + transactionId + " reason=" + rejectionReason(exception));
            throw exception;
        }
    }

    private FinancialTransactionResponse reverseInternal(Long transactionId) {
        FinancialTransaction original = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        if (original.getStatus() != TransactionStatus.COMPLETED) {
            throw new TransactionConflictException("Only completed transactions can be reversed.");
        }
        if (transactionRepository.existsByReversesId(transactionId)) {
            throw new TransactionConflictException(alreadyReversedMessage(transactionId));
        }

        List<LedgerEntry> originalEntries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        if (originalEntries.isEmpty()) {
            throw new IllegalStateException(
                    "Financial transaction " + transactionId + " has no ledger entries to reverse.");
        }

        Map<Long, BigDecimal> balanceDeltas = new HashMap<>();
        for (LedgerEntry entry : originalEntries) {
            LedgerAccount ledgerAccount = entry.getLedgerAccount();
            Account account = ledgerAccount == null ? null : ledgerAccount.getAccount();
            if (account == null) {
                continue;
            }
            BigDecimal balanceDelta = entry.getDirection() == LedgerEntryDirection.DEBIT
                    ? entry.getAmount()
                    : entry.getAmount().negate();
            balanceDeltas.merge(account.getId(), balanceDelta, BigDecimal::add);
        }
        if (balanceDeltas.isEmpty()) {
            throw new IllegalStateException(
                    "Financial transaction " + transactionId + " has no customer accounts to reverse.");
        }

        List<Long> affectedAccountIds = balanceDeltas.keySet().stream().sorted().toList();
        List<Account> lockedAccounts = accountRepository.findAllByIdForUpdate(affectedAccountIds);
        Map<Long, Account> accountsById = lockedAccounts.stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        for (Long accountId : affectedAccountIds) {
            if (!accountsById.containsKey(accountId)) {
                throw new AccountNotFoundException(accountId);
            }
        }

        if (transactionRepository.existsByReversesId(transactionId)) {
            throw new TransactionConflictException(alreadyReversedMessage(transactionId));
        }

        Map<Long, BigDecimal> resultingBalances = new HashMap<>();
        for (Long accountId : affectedAccountIds) {
            Account account = accountsById.get(accountId);
            if (account.getStatus() != AccountStatus.ACTIVE
                    && account.getStatus() != AccountStatus.SUSPENDED) {
                throw new TransactionConflictException(
                        "The account status does not permit a transaction reversal.");
            }
            BigDecimal resultingBalance = account.getBalance().add(balanceDeltas.get(accountId));
            if (resultingBalance.signum() < 0) {
                throw new TransactionConflictException(
                        "Insufficient funds to reverse financial transaction " + transactionId + ".");
            }
            if (resultingBalance.compareTo(MAX_AMOUNT) > 0) {
                throw new TransactionConflictException(
                        "Reversal would exceed NUMERIC(19,2) balance precision.");
            }
            resultingBalances.put(accountId, resultingBalance);
        }

        Instant timestamp = currentTimestamp();
        List<Account> updatedAccounts = new ArrayList<>(affectedAccountIds.size());
        for (Long accountId : affectedAccountIds) {
            Account account = accountsById.get(accountId);
            account.setBalance(resultingBalances.get(accountId));
            account.setUpdatedAt(timestamp);
            updatedAccounts.add(account);
        }

        FinancialTransaction reversal = new FinancialTransaction();
        reversal.setType(TransactionType.REVERSAL);
        reversal.setAmount(original.getAmount());
        reversal.setStatus(TransactionStatus.COMPLETED);
        reversal.setIdempotencyKey(REVERSAL_IDEMPOTENCY_PREFIX + transactionId);
        reversal.setRequestFingerprint(REVERSAL_IDEMPOTENCY_PREFIX + transactionId);
        reversal.setReverses(original);
        reversal.setCreatedAt(timestamp);
        FinancialTransaction savedReversal = transactionRepository.saveAndFlush(reversal);

        List<LedgerEntry> reversalEntries = originalEntries.stream()
                .map(entry -> ledgerEntry(savedReversal, entry.getLedgerAccount(), entry.getAmount(),
                        opposite(entry.getDirection())))
                .toList();
        ledgerEntryRepository.saveAllAndFlush(reversalEntries);
        accountRepository.saveAllAndFlush(updatedAccounts);
        verifyBalanced(savedReversal);
        auditService.record(AuditEventType.TRANSACTION_REVERSED,
                AuditEntityType.FINANCIAL_TRANSACTION, savedReversal.getId());
        OperationLog.infoAfterCommit(log, "financial.reverse", "committed",
                "reversalTransactionId=" + savedReversal.getId()
                        + " originalTransactionId=" + transactionId
                        + " accountIds=" + affectedAccountIds);
        return new FinancialTransactionResponse(savedReversal, affectedAccountIds);
    }

    private String alreadyReversedMessage(Long transactionId) {
        return "Financial transaction " + transactionId + " has already been reversed.";
    }

    private LedgerEntryDirection opposite(LedgerEntryDirection direction) {
        return direction == LedgerEntryDirection.DEBIT
                ? LedgerEntryDirection.CREDIT
                : LedgerEntryDirection.DEBIT;
    }

    @Transactional(readOnly = true)
    public FinancialTransactionResponse findById(Long transactionId) {
        try {
            FinancialTransaction transaction = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new TransactionNotFoundException(transactionId));
            OperationLog.debug(log, "financial.findById", "found", "transactionId=" + transactionId);
            return toResponse(transaction);
        } catch (TransactionNotFoundException exception) {
            OperationLog.warn(log, "financial.findById", "rejected",
                    "transactionId=" + transactionId + " reason=transaction_not_found");
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public FinancialTransactionHistoryResponse findAccountHistory(Long accountId, int page, int size) {
        try {
            validateHistoryPagination(page, size);
            if (!accountRepository.existsById(accountId)) {
                throw new AccountNotFoundException(accountId);
            }

            Page<FinancialTransaction> transactionPage = transactionRepository.findAccountHistory(
                    accountId, PageRequest.of(page, size));
            Map<Long, List<Long>> affectedAccountIdsByTransaction = loadAffectedAccountIds(
                    transactionPage.getContent());

            List<FinancialTransactionResponse> content = transactionPage.getContent().stream()
                    .map(transaction -> new FinancialTransactionResponse(transaction,
                            affectedAccountIdsByTransaction.getOrDefault(
                                    transaction.getId(), List.of())))
                    .toList();
            OperationLog.debug(log, "financial.history", "found",
                    "accountId=" + accountId + " page=" + page + " size=" + size
                            + " totalElements=" + transactionPage.getTotalElements());
            return new FinancialTransactionHistoryResponse(content, transactionPage.getNumber(),
                    transactionPage.getSize(), transactionPage.getTotalElements(),
                    transactionPage.getTotalPages());
        } catch (TransactionValidationException | AccountNotFoundException exception) {
            OperationLog.warn(log, "financial.history", "rejected",
                    "accountId=" + accountId + " page=" + page + " size=" + size
                            + " reason=" + rejectionReason(exception));
            throw exception;
        }
    }

    private FinancialTransactionResponse executeIdempotently(
            String idempotencyKey, String fingerprint, String operationName,
            Supplier<FinancialTransactionResponse> operation) {
        try {
            FinancialTransactionResponse response = transactionTemplate.execute(status -> {
                Optional<FinancialTransaction> existing =
                        transactionRepository.findByIdempotencyKey(idempotencyKey);
                if (existing.isPresent()) {
                    return replay(existing.get(), fingerprint, operationName);
                }
                return operation.get();
            });
            return Objects.requireNonNull(response, "Financial transaction operation returned no response.");
        } catch (DataIntegrityViolationException exception) {
            if (!isDuplicateIdempotencyKey(exception)) {
                throw exception;
            }
            FinancialTransactionResponse response = idempotencyResolutionTemplate.execute(status -> {
                FinancialTransaction winner = transactionRepository.findByIdempotencyKey(idempotencyKey)
                        .orElseThrow(() -> new IllegalStateException(
                                "Idempotency key conflict occurred but no winning transaction exists.", exception));
                return replay(winner, fingerprint, operationName);
            });
            return Objects.requireNonNull(response, "Idempotency resolution returned no response.");
        }
    }

    private FinancialTransactionResponse replay(FinancialTransaction existing, String fingerprint,
                                                String operationName) {
        if (!existing.getRequestFingerprint().equals(fingerprint)) {
            throw new TransactionConflictException(IDEMPOTENCY_MISMATCH_MESSAGE);
        }
        OperationLog.debug(log, operationName, "idempotent_replay",
                "transactionId=" + existing.getId());
        return toResponse(existing);
    }

    private String rejectionReason(RuntimeException exception) {
        if (exception instanceof TransactionValidationException) {
            return "validation_failed";
        }
        if (exception instanceof TransactionConflictException) {
            return "conflict";
        }
        if (exception instanceof TransactionNotFoundException) {
            return "transaction_not_found";
        }
        if (exception instanceof AccountNotFoundException) {
            return "account_not_found";
        }
        return "rejected";
    }

    private FinancialTransactionResponse toResponse(FinancialTransaction transaction) {
        return new FinancialTransactionResponse(transaction,
                transactionRepository.findAffectedAccountIds(transaction.getId()));
    }

    private Map<Long, List<Long>> loadAffectedAccountIds(List<FinancialTransaction> transactions) {
        if (transactions.isEmpty()) {
            return Map.of();
        }
        List<Long> transactionIds = transactions.stream().map(FinancialTransaction::getId).toList();
        Map<Long, List<Long>> affectedAccountIdsByTransaction = new HashMap<>();
        for (TransactionAccountProjection projection : transactionRepository.findAffectedAccounts(
                transactionIds)) {
            affectedAccountIdsByTransaction
                    .computeIfAbsent(projection.getTransactionId(), ignored -> new ArrayList<>())
                    .add(projection.getAccountId());
        }
        return affectedAccountIdsByTransaction;
    }

    private void validateHistoryPagination(int page, int size) {
        if (page < 0) {
            throw new TransactionValidationException("History page must be zero or greater.");
        }
        if (size < 1) {
            throw new TransactionValidationException("History page size must be at least 1.");
        }
        if (size > MAX_HISTORY_PAGE_SIZE) {
            throw new TransactionValidationException(
                    "History page size must not exceed " + MAX_HISTORY_PAGE_SIZE + ".");
        }
    }

    private boolean isDuplicateIdempotencyKey(DataIntegrityViolationException exception) {
        return isConstraintViolation(exception, IDEMPOTENCY_KEY_CONSTRAINT);
    }

    private boolean isConstraintViolation(DataIntegrityViolationException exception, String constraintName) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraintViolation
                    && constraintName.equalsIgnoreCase(constraintViolation.getConstraintName())) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null && message.contains(constraintName)) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private String validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new TransactionValidationException(
                    "Idempotency-Key header is required and must not be blank.");
        }
        if (idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new TransactionValidationException(
                    "Idempotency-Key header must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters.");
        }
        if (idempotencyKey.startsWith(REVERSAL_IDEMPOTENCY_PREFIX)) {
            throw new TransactionValidationException(
                    "Idempotency-Key header must not use the reserved "
                            + REVERSAL_IDEMPOTENCY_PREFIX + " prefix.");
        }
        return idempotencyKey;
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
