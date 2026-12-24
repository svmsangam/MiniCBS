package com.minicbs.minicbs.transaction.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public class WithdrawalRequest {

    @NotNull
    @Positive
    private Long accountId;

    @NotNull
    @Positive
    private BigDecimal amount;

    @JsonAnySetter
    public void rejectUnsupportedProperty(String propertyName, JsonNode value) {
        throw new IllegalArgumentException("Unsupported withdrawal property: " + propertyName);
    }

    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
}
