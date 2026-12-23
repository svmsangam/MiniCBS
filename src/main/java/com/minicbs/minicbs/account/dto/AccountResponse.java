package com.minicbs.minicbs.account.dto;

import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;

import java.math.BigDecimal;
import java.time.Instant;

public class AccountResponse {

    private final Long id;
    private final String accountNumber;
    private final Long customerId;
    private final AccountType type;
    private final AccountStatus status;
    private final BigDecimal balance;
    private final Instant openedAt;
    private final Instant updatedAt;
    private final Long version;

    public AccountResponse(Account account) {
        this.id = account.getId();
        this.accountNumber = account.getAccountNumber();
        this.customerId = account.getCustomer().getId();
        this.type = account.getType();
        this.status = account.getStatus();
        this.balance = account.getBalance();
        this.openedAt = account.getOpenedAt();
        this.updatedAt = account.getUpdatedAt();
        this.version = account.getVersion();
    }

    public Long getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public Long getCustomerId() { return customerId; }
    public AccountType getType() { return type; }
    public AccountStatus getStatus() { return status; }
    public BigDecimal getBalance() { return balance; }
    public Instant getOpenedAt() { return openedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
