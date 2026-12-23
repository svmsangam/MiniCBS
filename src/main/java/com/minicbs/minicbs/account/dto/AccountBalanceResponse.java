package com.minicbs.minicbs.account.dto;

import java.math.BigDecimal;

public class AccountBalanceResponse {

    private final Long accountId;
    private final BigDecimal balance;

    public AccountBalanceResponse(Long accountId, BigDecimal balance) {
        this.accountId = accountId;
        this.balance = balance;
    }

    public Long getAccountId() { return accountId; }
    public BigDecimal getBalance() { return balance; }
}
