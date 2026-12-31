package com.minicbs.minicbs.account.service;

import com.minicbs.minicbs.account.dto.AccountBalanceResponse;
import com.minicbs.minicbs.account.dto.AccountResponse;
import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.exception.AccountConflictException;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.account.entity.LedgerAccountType;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.exception.CustomerNotFoundException;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.operations.logging.OperationLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

@Service
public class AccountService {

    private static final Logger logger = LoggerFactory.getLogger(AccountService.class);
    private static final BigDecimal ZERO_BALANCE = new BigDecimal("0.00");

    private final AccountRepository accountRepository;
    private final LedgerAccountRepository ledgerAccountRepository;
    private final CustomerRepository customerRepository;
    private final Clock clock;

    public AccountService(AccountRepository accountRepository,
                          LedgerAccountRepository ledgerAccountRepository,
                          CustomerRepository customerRepository,
                          Clock clock) {
        this.accountRepository = accountRepository;
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.customerRepository = customerRepository;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse create(Long customerId, AccountType type) {
        OperationLog.debug(logger, "account.create", "started",
                "customerId=" + customerId + " type=" + type);
        Customer customer = customerRepository.findByIdForUpdate(customerId)
                .orElseGet(() -> {
                    OperationLog.warn(logger, "account.create", "rejected",
                            "reason=customer_not_found customerId=" + customerId);
                    throw new CustomerNotFoundException(customerId);
                });
        if (customer.getStatus() != CustomerStatus.ACTIVE) {
            OperationLog.warn(logger, "account.create", "rejected",
                    "reason=customer_inactive customerId=" + customerId);
            throw new AccountConflictException("An account can only be opened for an active customer.");
        }

        Instant now = currentTimestamp();
        Account account = new Account();
        account.setAccountNumber(formatAccountNumber(accountRepository.nextAccountNumberValue()));
        account.setCustomer(customer);
        account.setType(type);
        account.setStatus(AccountStatus.ACTIVE);
        account.setBalance(ZERO_BALANCE);
        account.setOpenedAt(now);
        account.setUpdatedAt(now);

        Account savedAccount = accountRepository.saveAndFlush(account);
        LedgerAccount ledgerAccount = new LedgerAccount();
        ledgerAccount.setAccount(savedAccount);
        ledgerAccount.setCode("CUSTOMER-" + savedAccount.getId());
        ledgerAccount.setAccountType(LedgerAccountType.CUSTOMER);
        ledgerAccountRepository.saveAndFlush(ledgerAccount);

        OperationLog.infoAfterCommit(logger, "account.create", "committed",
                "accountId=" + savedAccount.getId() + " customerId=" + customerId
                        + " type=" + savedAccount.getType());
        return new AccountResponse(savedAccount);
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(Long accountId) {
        Account account = findAccount(accountId, "account.findById");
        OperationLog.debug(logger, "account.findById", "found", "accountId=" + accountId);
        return new AccountResponse(account);
    }

    @Transactional(readOnly = true)
    public AccountBalanceResponse findBalance(Long accountId) {
        Account account = findAccount(accountId, "account.findBalance");
        OperationLog.debug(logger, "account.findBalance", "found", "accountId=" + accountId);
        return new AccountBalanceResponse(account.getId(), account.getBalance());
    }

    @Transactional
    public AccountResponse changeStatus(Long accountId, AccountStatus requestedStatus, Long expectedVersion) {
        OperationLog.debug(logger, "account.changeStatus", "started",
                "accountId=" + accountId + " requestedStatus=" + requestedStatus);
        Account account = findAccount(accountId, "account.changeStatus");
        if (!Objects.equals(account.getVersion(), expectedVersion)) {
            OperationLog.warn(logger, "account.changeStatus", "rejected",
                    "reason=version_conflict accountId=" + accountId);
            throw new AccountConflictException("The account was changed by another request. Reload it and retry.");
        }

        if (requestedStatus == AccountStatus.ACTIVE) {
            Long customerId = account.getCustomer().getId();
            Customer customer = customerRepository.findByIdForUpdate(customerId)
                    .orElseGet(() -> {
                        OperationLog.warn(logger, "account.changeStatus", "rejected",
                                "reason=customer_not_found accountId=" + accountId
                                        + " customerId=" + customerId);
                        throw new CustomerNotFoundException(customerId);
                    });
            if (customer.getStatus() != CustomerStatus.ACTIVE) {
                OperationLog.warn(logger, "account.changeStatus", "rejected",
                        "reason=customer_inactive accountId=" + accountId
                                + " customerId=" + customerId);
                throw new AccountConflictException("An account cannot be activated while its customer is inactive.");
            }
        }

        account.setStatus(requestedStatus);
        account.setUpdatedAt(currentTimestamp());
        Account saved;
        try {
            saved = accountRepository.saveAndFlush(account);
        } catch (OptimisticLockingFailureException exception) {
            OperationLog.warn(logger, "account.changeStatus", "rejected",
                    "reason=version_conflict accountId=" + accountId);
            throw new AccountConflictException("The account was changed by another request. Reload it and retry.");
        }
        OperationLog.infoAfterCommit(logger, "account.changeStatus", "committed",
                "accountId=" + saved.getId() + " status=" + saved.getStatus());
        return new AccountResponse(saved);
    }

    private Account findAccount(Long accountId, String operation) {
        return accountRepository.findById(accountId)
                .orElseGet(() -> {
                    OperationLog.warn(logger, operation, "rejected",
                            "reason=not_found accountId=" + accountId);
                    throw new AccountNotFoundException(accountId);
                });
    }

    private String formatAccountNumber(Long sequenceValue) {
        return "ACC" + String.format(Locale.ROOT, "%012d", sequenceValue);
    }

    private Instant currentTimestamp() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
