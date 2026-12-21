package com.minicbs.minicbs.account.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import com.minicbs.minicbs.account.entity.AccountType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class CreateAccountRequest {

    @NotNull
    @Positive
    private Long customerId;

    @NotNull
    private AccountType type;

    @JsonAnySetter
    public void rejectUnsupportedProperty(String propertyName, JsonNode value) {
        throw new IllegalArgumentException("Unsupported account creation property: " + propertyName);
    }

    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public AccountType getType() { return type; }
    public void setType(AccountType type) { this.type = type; }
}
