package com.minicbs.minicbs.transaction.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public class TransferRequest {

    @NotNull
    @Positive
    private Long sourceAccountId;

    @NotNull
    @Positive
    private Long destinationAccountId;

    @NotNull
    @Positive
    private BigDecimal amount;

    @JsonAnySetter
    public void rejectUnsupportedProperty(String propertyName, JsonNode value) {
        throw new IllegalArgumentException("Unsupported transfer property: " + propertyName);
    }

    public Long getSourceAccountId() { return sourceAccountId; }
    public void setSourceAccountId(Long sourceAccountId) { this.sourceAccountId = sourceAccountId; }
    public Long getDestinationAccountId() { return destinationAccountId; }
    public void setDestinationAccountId(Long destinationAccountId) { this.destinationAccountId = destinationAccountId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
}
