package com.minicbs.minicbs.transaction.concurrency;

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
import com.minicbs.minicbs.transaction.entity.LedgerEntry;
import com.minicbs.minicbs.transaction.entity.LedgerEntryDirection;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;
import com.minicbs.minicbs.transaction.exception.TransactionConflictException;
import com.minicbs.minicbs.transaction.repository.FinancialTransactionRepository;
import com.minicbs.minicbs.transaction.repository.LedgerEntryRepository;
import com.minicbs.minicbs.transaction.service.FinancialTransactionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class FinancialTransactionConcurrencyTest {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private FinancialTransactionRepository transactionRepository;
    @Autowired private LedgerEntryRepository ledgerEntryRepository;
    @Autowired private FinancialTransactionService transactionService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    private Customer customer;
    private Account account;
    private Account destinationAccount;

    @BeforeEach
    void createCustomerAndAccounts() {
        Instant now = Instant.now();
        customer = new Customer();
        customer.setFirstName("Transaction");
        customer.setLastName("ConcurrencyTest");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        customer = customerRepository.saveAndFlush(customer);

        long accountSequence = System.nanoTime();
        account = createAccount(customer, "ACC" + String.format("%012d", accountSequence),
                new BigDecimal("100.00"), now);
        destinationAccount = createAccount(customer, "ACC" + String.format("%012d", accountSequence + 1),
                new BigDecimal("100.00"), now);
    }

    @AfterEach
    void removeTestRecords() {
        deleteTransactionsForAccount(account);
        deleteTransactionsForAccount(destinationAccount);
        deleteAccountAndLedgerMapping(account);
        deleteAccountAndLedgerMapping(destinationAccount);
        if (customer != null) {
            customerRepository.deleteById(customer.getId());
        }
    }

    @Test
    void concurrentWithdrawalsSerializeAndNeverOverdrawAccount() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        Long accountId = account.getId();
        AtomicInteger lockHolderPid = new AtomicInteger();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        CountDownLatch attemptsStarted = new CountDownLatch(3);
        ExecutorService executor = Executors.newFixedThreadPool(4);

        try {
            Future<?> lockHolder = executor.submit(() -> inTransaction(() -> {
                Integer backendPid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                lockHolderPid.set(backendPid == null ? 0 : backendPid);
                accountRepository.findByIdForUpdate(accountId).orElseThrow();
                lockHeld.countDown();
                await(releaseLock);
                return null;
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS), "Lock holder should acquire the account lock");
            int blockerPid = lockHolderPid.get();
            assertTrue(blockerPid > 0, "Lock holder PostgreSQL backend PID should be captured");

            List<Future<OperationOutcome>> futures = IntStream.range(0, 3)
                    .mapToObj(index -> executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.withdraw(
                                "concurrent-withdrawal-" + index, accountId, new BigDecimal("40.00")));
                    }))
                    .toList();
            assertTrue(attemptsStarted.await(5, TimeUnit.SECONDS), "All withdrawal attempts should start");
            awaitAccountLockWaiters(3, blockerPid);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
            List<OperationOutcome> outcomes = awaitOutcomes(futures);

            List<FinancialTransactionResponse> successes = outcomes.stream()
                    .filter(OperationOutcome::succeeded)
                    .map(OperationOutcome::response)
                    .toList();
            assertEquals(2, successes.size());
            assertEquals(1, outcomes.stream().filter(outcome -> outcome.conflict() != null).count());

            Account reloaded = accountRepository.findById(accountId).orElseThrow();
            assertEquals(new BigDecimal("20.00"), reloaded.getBalance());
            assertTrue(reloaded.getBalance().signum() >= 0, "Account balance must remain nonnegative");

            assertEquals(transactionCountBefore + 2, transactionRepository.count());
            assertEquals(ledgerEntryCountBefore + 4, ledgerEntryRepository.count());
            assertEquals(2, countTransactionsByFingerprint("WITHDRAWAL:" + accountId + ":40.00"));

            for (FinancialTransactionResponse success : successes) {
                FinancialTransaction persisted = transactionRepository.findById(success.getId()).orElseThrow();
                assertEquals(TransactionType.WITHDRAWAL, persisted.getType());
                assertEquals(TransactionStatus.COMPLETED, persisted.getStatus());
                assertEquals(new BigDecimal("40.00"), persisted.getAmount());
                assertWithdrawalPosting(success.getId(), accountId, new BigDecimal("40.00"));
            }
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentOppositeDirectionTransfersPreserveBalancesAndLedgerIntegrity() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        Long accountId = account.getId();
        Long destinationAccountId = destinationAccount.getId();
        List<Long> sortedAccountIds = List.of(accountId, destinationAccountId).stream().sorted().toList();
        AtomicInteger lockHolderPid = new AtomicInteger();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        CountDownLatch attemptsStarted = new CountDownLatch(4);
        ExecutorService executor = Executors.newFixedThreadPool(5);

        try {
            Future<?> lockHolder = executor.submit(() -> inTransaction(() -> {
                Integer backendPid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                lockHolderPid.set(backendPid == null ? 0 : backendPid);
                accountRepository.findAllByIdForUpdate(sortedAccountIds);
                lockHeld.countDown();
                await(releaseLock);
                return null;
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS), "Lock holder should acquire both account locks");
            int blockerPid = lockHolderPid.get();
            assertTrue(blockerPid > 0, "Lock holder PostgreSQL backend PID should be captured");

            List<Future<OperationOutcome>> accountToDestinationFutures = IntStream.range(0, 2)
                    .mapToObj(index -> executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.transfer(
                                "concurrent-transfer-a-" + index, accountId, destinationAccountId,
                                new BigDecimal("80.00")));
                    }))
                    .toList();
            List<Future<OperationOutcome>> destinationToAccountFutures = IntStream.range(0, 2)
                    .mapToObj(index -> executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.transfer(
                                "concurrent-transfer-b-" + index, destinationAccountId, accountId,
                                new BigDecimal("20.00")));
                    }))
                    .toList();
            assertTrue(attemptsStarted.await(5, TimeUnit.SECONDS), "All transfer attempts should start");
            awaitAccountLockWaiters(4, blockerPid);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
            List<OperationOutcome> accountToDestination = awaitOutcomes(accountToDestinationFutures);
            List<OperationOutcome> destinationToAccount = awaitOutcomes(destinationToAccountFutures);

            List<FinancialTransactionResponse> accountToDestinationSuccesses = accountToDestination.stream()
                    .filter(OperationOutcome::succeeded).map(OperationOutcome::response).toList();
            List<FinancialTransactionResponse> destinationToAccountSuccesses = destinationToAccount.stream()
                    .filter(OperationOutcome::succeeded).map(OperationOutcome::response).toList();
            assertEquals(1, accountToDestinationSuccesses.size());
            assertEquals(1, accountToDestination.stream().filter(outcome -> outcome.conflict() != null).count());
            assertEquals(2, destinationToAccountSuccesses.size());
            assertEquals(0, destinationToAccount.stream().filter(outcome -> outcome.conflict() != null).count());

            Account reloadedAccount = accountRepository.findById(accountId).orElseThrow();
            Account reloadedDestination = accountRepository.findById(destinationAccountId).orElseThrow();
            assertEquals(new BigDecimal("60.00"), reloadedAccount.getBalance());
            assertEquals(new BigDecimal("140.00"), reloadedDestination.getBalance());
            assertTrue(reloadedAccount.getBalance().signum() >= 0, "Source account balance must remain nonnegative");
            assertTrue(reloadedDestination.getBalance().signum() >= 0,
                    "Destination account balance must remain nonnegative");
            assertEquals(new BigDecimal("200.00"),
                    reloadedAccount.getBalance().add(reloadedDestination.getBalance()));

            assertEquals(transactionCountBefore + 3, transactionRepository.count());
            assertEquals(ledgerEntryCountBefore + 6, ledgerEntryRepository.count());
            assertEquals(1, countTransactionsByFingerprint("TRANSFER:" + accountId + ":"
                    + destinationAccountId + ":80.00"));
            assertEquals(2, countTransactionsByFingerprint("TRANSFER:" + destinationAccountId + ":"
                    + accountId + ":20.00"));

            for (FinancialTransactionResponse success : accountToDestinationSuccesses) {
                FinancialTransaction persisted = transactionRepository.findById(success.getId()).orElseThrow();
                assertEquals(TransactionType.TRANSFER, persisted.getType());
                assertEquals(TransactionStatus.COMPLETED, persisted.getStatus());
                assertEquals(new BigDecimal("80.00"), persisted.getAmount());
                assertTransferPosting(success.getId(), accountId, destinationAccountId, new BigDecimal("80.00"));
            }
            for (FinancialTransactionResponse success : destinationToAccountSuccesses) {
                FinancialTransaction persisted = transactionRepository.findById(success.getId()).orElseThrow();
                assertEquals(TransactionType.TRANSFER, persisted.getType());
                assertEquals(TransactionStatus.COMPLETED, persisted.getStatus());
                assertEquals(new BigDecimal("20.00"), persisted.getAmount());
                assertTransferPosting(success.getId(), destinationAccountId, accountId, new BigDecimal("20.00"));
            }
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentIdenticalRequestsWithSameIdempotencyKeyReturnSameResultAndApplyOnce() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        Long accountId = account.getId();
        AtomicInteger lockHolderPid = new AtomicInteger();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        CountDownLatch attemptsStarted = new CountDownLatch(3);
        ExecutorService executor = Executors.newFixedThreadPool(4);

        try {
            Future<?> lockHolder = executor.submit(() -> inTransaction(() -> {
                Integer backendPid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                lockHolderPid.set(backendPid == null ? 0 : backendPid);
                accountRepository.findByIdForUpdate(accountId).orElseThrow();
                lockHeld.countDown();
                await(releaseLock);
                return null;
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS), "Lock holder should acquire the account lock");
            int blockerPid = lockHolderPid.get();
            assertTrue(blockerPid > 0, "Lock holder PostgreSQL backend PID should be captured");

            List<Future<FinancialTransactionResponse>> futures = IntStream.range(0, 3)
                    .mapToObj(ignored -> executor.submit(() -> {
                        attemptsStarted.countDown();
                        return transactionService.deposit("concurrent-identical-key", accountId,
                                new BigDecimal("25.00"));
                    }))
                    .toList();
            assertTrue(attemptsStarted.await(5, TimeUnit.SECONDS), "All duplicate requests should start");
            awaitAccountLockWaiters(3, blockerPid);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
            Set<Long> transactionIds = new HashSet<>();
            for (Future<FinancialTransactionResponse> future : futures) {
                transactionIds.add(future.get(10, TimeUnit.SECONDS).getId());
            }

            assertEquals(1, transactionIds.size());
            Long transactionId = transactionIds.iterator().next();
            assertEquals(new BigDecimal("125.00"),
                    accountRepository.findById(accountId).orElseThrow().getBalance());
            assertEquals(transactionCountBefore + 1, transactionRepository.count());
            assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
            FinancialTransaction persisted = transactionRepository.findById(transactionId).orElseThrow();
            assertEquals("concurrent-identical-key", persisted.getIdempotencyKey());
            assertEquals("DEPOSIT:" + accountId + ":25.00", persisted.getRequestFingerprint());
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDuplicateKeyWithDifferentRequestsAllowsOneWinnerAndRollsBackLoser() throws Exception {
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        Long accountId = account.getId();
        Long destinationAccountId = destinationAccount.getId();
        List<Long> sortedAccountIds = List.of(accountId, destinationAccountId).stream().sorted().toList();
        AtomicInteger lockHolderPid = new AtomicInteger();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        CountDownLatch attemptsStarted = new CountDownLatch(2);
        ExecutorService executor = Executors.newFixedThreadPool(3);

        try {
            Future<?> lockHolder = executor.submit(() -> inTransaction(() -> {
                Integer backendPid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                lockHolderPid.set(backendPid == null ? 0 : backendPid);
                accountRepository.findAllByIdForUpdate(sortedAccountIds);
                lockHeld.countDown();
                await(releaseLock);
                return null;
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS), "Lock holder should acquire both account locks");
            int blockerPid = lockHolderPid.get();
            assertTrue(blockerPid > 0, "Lock holder PostgreSQL backend PID should be captured");

            List<Future<OperationOutcome>> futures = List.of(
                    executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.deposit(
                                "concurrent-mismatch-key", accountId, new BigDecimal("25.00")));
                    }),
                    executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.withdraw(
                                "concurrent-mismatch-key", destinationAccountId, new BigDecimal("15.00")));
                    }));
            assertTrue(attemptsStarted.await(5, TimeUnit.SECONDS), "Both conflicting requests should start");
            awaitAccountLockWaiters(2, blockerPid);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
            List<OperationOutcome> outcomes = awaitOutcomes(futures);

            List<FinancialTransactionResponse> successes = outcomes.stream()
                    .filter(OperationOutcome::succeeded)
                    .map(OperationOutcome::response)
                    .toList();
            assertEquals(1, successes.size());
            assertEquals(1, outcomes.stream().filter(outcome -> outcome.conflict() != null).count());

            FinancialTransaction persisted = transactionRepository
                    .findByIdempotencyKey("concurrent-mismatch-key").orElseThrow();
            FinancialTransactionResponse winner = successes.get(0);
            assertEquals(winner.getId(), persisted.getId());
            assertEquals(transactionCountBefore + 1, transactionRepository.count());
            assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
            assertEquals(1, countTransactionsByIdempotencyKey("concurrent-mismatch-key"));

            BigDecimal accountBalance = accountRepository.findById(accountId).orElseThrow().getBalance();
            BigDecimal destinationBalance =
                    accountRepository.findById(destinationAccountId).orElseThrow().getBalance();
            if (persisted.getType() == TransactionType.DEPOSIT) {
                assertEquals(new BigDecimal("125.00"), accountBalance);
                assertEquals(new BigDecimal("100.00"), destinationBalance);
                assertEquals("DEPOSIT:" + accountId + ":25.00", persisted.getRequestFingerprint());
            } else {
                assertEquals(TransactionType.WITHDRAWAL, persisted.getType());
                assertEquals(new BigDecimal("100.00"), accountBalance);
                assertEquals(new BigDecimal("85.00"), destinationBalance);
                assertEquals("WITHDRAWAL:" + destinationAccountId + ":15.00",
                        persisted.getRequestFingerprint());
            }
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentReversalsOfSameTransactionAllowOneSuccessAndRollbackOthers() throws Exception {
        FinancialTransactionResponse original = transactionService.deposit(
                "concurrent-reversal-source", account.getId(), new BigDecimal("25.00"));
        Long originalId = original.getId();
        Long accountId = account.getId();
        long transactionCountBefore = transactionRepository.count();
        long ledgerEntryCountBefore = ledgerEntryRepository.count();
        AtomicInteger lockHolderPid = new AtomicInteger();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        CountDownLatch attemptsStarted = new CountDownLatch(3);
        ExecutorService executor = Executors.newFixedThreadPool(4);

        try {
            Future<?> lockHolder = executor.submit(() -> inTransaction(() -> {
                Integer backendPid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                lockHolderPid.set(backendPid == null ? 0 : backendPid);
                accountRepository.findByIdForUpdate(accountId).orElseThrow();
                lockHeld.countDown();
                await(releaseLock);
                return null;
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS), "Lock holder should acquire the account lock");
            int blockerPid = lockHolderPid.get();
            assertTrue(blockerPid > 0, "Lock holder PostgreSQL backend PID should be captured");

            List<Future<OperationOutcome>> futures = IntStream.range(0, 3)
                    .mapToObj(index -> executor.submit(() -> {
                        attemptsStarted.countDown();
                        return attempt(() -> transactionService.reverse(originalId));
                    }))
                    .toList();
            assertTrue(attemptsStarted.await(5, TimeUnit.SECONDS), "All reversal attempts should start");
            awaitAccountLockWaiters(3, blockerPid);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
            List<OperationOutcome> outcomes = awaitOutcomes(futures);

            List<FinancialTransactionResponse> successes = outcomes.stream()
                    .filter(OperationOutcome::succeeded)
                    .map(OperationOutcome::response)
                    .toList();
            assertEquals(1, successes.size());
            assertEquals(2, outcomes.stream().filter(outcome -> outcome.conflict() != null).count());

            FinancialTransactionResponse reversal = successes.get(0);
            assertEquals(new BigDecimal("100.00"),
                    accountRepository.findById(accountId).orElseThrow().getBalance());
            assertEquals(transactionCountBefore + 1, transactionRepository.count());
            assertEquals(ledgerEntryCountBefore + 2, ledgerEntryRepository.count());
            assertEquals(1L, countReversalsFor(originalId));

            FinancialTransaction persistedReversal =
                    transactionRepository.findById(reversal.getId()).orElseThrow();
            assertEquals(TransactionType.REVERSAL, persistedReversal.getType());
            assertEquals(TransactionStatus.COMPLETED, persistedReversal.getStatus());
            assertEquals(new BigDecimal("25.00"), persistedReversal.getAmount());
            assertEquals(originalId, persistedReversal.getReverses().getId());
            List<LedgerEntry> reversalEntries =
                    ledgerEntryRepository.findAllByTransactionId(reversal.getId());
            assertEquals(2, reversalEntries.size());
            assertEntry(reversal.getId(), "CUSTOMER-" + accountId, "DEBIT", new BigDecimal("25.00"));
            assertEntry(reversal.getId(), "CASH_CLEARING", "CREDIT", new BigDecimal("25.00"));
            assertBalanced(reversalEntries);

            List<LedgerEntry> originalEntries =
                    ledgerEntryRepository.findAllByTransactionId(originalId);
            assertEquals(2, originalEntries.size());
            assertEntry(originalId, "CUSTOMER-" + accountId, "CREDIT", new BigDecimal("25.00"));
            assertEntry(originalId, "CASH_CLEARING", "DEBIT", new BigDecimal("25.00"));
            assertBalanced(originalEntries);
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    private long countReversalsFor(Long originalTransactionId) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM financial_transactions WHERE reverses_transaction_id = ?
                """, Long.class, originalTransactionId);
        return count == null ? 0 : count;
    }

    private long countTransactionsByIdempotencyKey(String idempotencyKey) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM financial_transactions WHERE idempotency_key = ?
                """, Long.class, idempotencyKey);
        return count == null ? 0 : count;
    }

    private Account createAccount(Customer owner, String accountNumber, BigDecimal balance, Instant now) {
        Account created = new Account();
        created.setAccountNumber(accountNumber);
        created.setCustomer(owner);
        created.setType(AccountType.SAVINGS);
        created.setStatus(AccountStatus.ACTIVE);
        created.setBalance(balance);
        created.setOpenedAt(now);
        created.setUpdatedAt(now);
        created = accountRepository.saveAndFlush(created);

        LedgerAccount ledger = new LedgerAccount();
        ledger.setAccount(created);
        ledger.setCode("CUSTOMER-" + created.getId());
        ledger.setAccountType(LedgerAccountType.CUSTOMER);
        ledgerAccountRepository.saveAndFlush(ledger);
        return created;
    }

    private void deleteTransactionsForAccount(Account testAccount) {
        if (testAccount == null) {
            return;
        }
        List<Long> transactionIds = jdbcTemplate.queryForList("""
                SELECT DISTINCT le.transaction_id FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE la.account_id = ?
                """, Long.class, testAccount.getId());
        for (Long transactionId : transactionIds.stream().sorted(Comparator.reverseOrder()).toList()) {
            jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id = ?", transactionId);
            jdbcTemplate.update("DELETE FROM financial_transactions WHERE id = ?", transactionId);
        }
    }

    private void deleteAccountAndLedgerMapping(Account accountToDelete) {
        if (accountToDelete == null) {
            return;
        }
        ledgerAccountRepository.findByAccountId(accountToDelete.getId())
                .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
        accountRepository.deleteById(accountToDelete.getId());
    }

    private OperationOutcome attempt(Supplier<FinancialTransactionResponse> operation) {
        try {
            return new OperationOutcome(operation.get(), null);
        } catch (TransactionConflictException conflict) {
            return new OperationOutcome(null, conflict);
        }
    }

    private List<OperationOutcome> awaitOutcomes(List<Future<OperationOutcome>> futures) throws Exception {
        List<OperationOutcome> outcomes = new ArrayList<>();
        for (Future<OperationOutcome> future : futures) {
            try {
                outcomes.add(future.get(10, TimeUnit.SECONDS));
            } catch (ExecutionException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof Exception checked) {
                    throw checked;
                }
                throw new IllegalStateException("Unexpected concurrent operation failure", cause);
            }
        }
        return outcomes;
    }

    private void awaitAccountLockWaiters(int expectedWaiters, int blockerPid) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (countAccountLockWaiters(blockerPid) == expectedWaiters) {
                return;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(
                        "Interrupted while waiting for PostgreSQL account lock waiters", exception);
            }
        }
        assertEquals(expectedWaiters, countAccountLockWaiters(blockerPid),
                "Expected competing transactions to be waiting on PostgreSQL account locks");
    }

    private long countAccountLockWaiters(int blockerPid) {
        Long waiting = jdbcTemplate.queryForObject("""
                WITH RECURSIVE blocked(pid) AS (
                    SELECT waiting.pid
                    FROM pg_stat_activity waiting
                    WHERE waiting.state = 'active'
                      AND waiting.wait_event_type = 'Lock'
                      AND ? = ANY(pg_blocking_pids(waiting.pid))
                    UNION
                    SELECT waiting.pid
                    FROM pg_stat_activity waiting
                    JOIN blocked blocker ON blocker.pid = ANY(pg_blocking_pids(waiting.pid))
                    WHERE waiting.state = 'active'
                      AND waiting.wait_event_type = 'Lock'
                )
                SELECT COUNT(DISTINCT pid) FROM blocked
                """, Long.class, blockerPid);
        return waiting == null ? 0 : waiting;
    }

    private long countTransactionsByFingerprint(String fingerprint) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM financial_transactions WHERE request_fingerprint = ?
                """, Long.class, fingerprint);
        return count == null ? 0 : count;
    }

    private void assertWithdrawalPosting(Long transactionId, Long accountId, BigDecimal amount) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());
        assertEntry(transactionId, "CUSTOMER-" + accountId, "DEBIT", amount);
        assertEntry(transactionId, "CASH_CLEARING", "CREDIT", amount);
        assertBalanced(entries);
    }

    private void assertTransferPosting(Long transactionId, Long sourceAccountId,
                                       Long destinationAccountId, BigDecimal amount) {
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionId(transactionId);
        assertEquals(2, entries.size());
        assertEntry(transactionId, "CUSTOMER-" + sourceAccountId, "DEBIT", amount);
        assertEntry(transactionId, "CUSTOMER-" + destinationAccountId, "CREDIT", amount);
        Integer clearingEntries = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ledger_entries le
                JOIN ledger_accounts la ON la.id = le.ledger_account_id
                WHERE le.transaction_id = ? AND la.code = 'CASH_CLEARING'
                """, Integer.class, transactionId);
        assertEquals(0, clearingEntries);
        assertBalanced(entries);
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

    private <T> T inTransaction(Callable<T> action) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try {
                return action.call();
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS), "Timed out waiting for concurrency coordination");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while coordinating transaction concurrency test", exception);
        }
    }

    private record OperationOutcome(FinancialTransactionResponse response,
                                    TransactionConflictException conflict) {
        boolean succeeded() {
            return response != null;
        }
    }
}
