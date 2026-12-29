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
        Customer customer = customerRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        if (customer.getStatus() != CustomerStatus.ACTIVE) {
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

        return new AccountResponse(savedAccount);
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(Long accountId) {
        return new AccountResponse(findAccount(accountId));
    }

    @Transactional(readOnly = true)
    public AccountBalanceResponse findBalance(Long accountId) {
        Account account = findAccount(accountId);
        return new AccountBalanceResponse(account.getId(), account.getBalance());
    }

    @Transactional
    public AccountResponse changeStatus(Long accountId, AccountStatus requestedStatus, Long expectedVersion) {
        Account account = findAccount(accountId);
        if (!Objects.equals(account.getVersion(), expectedVersion)) {
            throw new AccountConflictException("The account was changed by another request. Reload it and retry.");
        }

        if (requestedStatus == AccountStatus.ACTIVE) {
            Customer customer = customerRepository.findByIdForUpdate(account.getCustomer().getId())
                    .orElseThrow(() -> new CustomerNotFoundException(account.getCustomer().getId()));
            if (customer.getStatus() != CustomerStatus.ACTIVE) {
                throw new AccountConflictException("An account cannot be activated while its customer is inactive.");
            }
        }

        account.setStatus(requestedStatus);
        account.setUpdatedAt(currentTimestamp());
        try {
            return new AccountResponse(accountRepository.saveAndFlush(account));
        } catch (OptimisticLockingFailureException exception) {
            throw new AccountConflictException("The account was changed by another request. Reload it and retry.");
        }
    }

    private Account findAccount(Long accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private String formatAccountNumber(Long sequenceValue) {
        return "ACC" + String.format(Locale.ROOT, "%012d", sequenceValue);
    }

    private Instant currentTimestamp() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
