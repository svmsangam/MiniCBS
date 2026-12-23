package com.minicbs.minicbs.account.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import com.minicbs.minicbs.account.entity.AccountStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public class ChangeAccountStatusRequest {

    @NotNull
    private AccountStatus status;

    @NotNull
    @PositiveOrZero
    private Long version;

    @JsonAnySetter
    public void rejectUnsupportedProperty(String propertyName, JsonNode value) {
        throw new IllegalArgumentException("Unsupported account status property: " + propertyName);
    }

    public AccountStatus getStatus() { return status; }
    public void setStatus(AccountStatus status) { this.status = status; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
