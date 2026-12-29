package com.minicbs.minicbs.transaction.dto;

import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import com.minicbs.minicbs.transaction.entity.TransactionStatus;
import com.minicbs.minicbs.transaction.entity.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public class FinancialTransactionResponse {
    private final Long id;
    private final TransactionType type;
    private final BigDecimal amount;
    private final TransactionStatus status;
    private final Instant createdAt;
    private final List<Long> affectedAccountIds;

    public FinancialTransactionResponse(FinancialTransaction transaction,
                                        List<Long> affectedAccountIds) {
        this.id = transaction.getId();
        this.type = transaction.getType();
        this.amount = transaction.getAmount();
        this.status = transaction.getStatus();
        this.createdAt = transaction.getCreatedAt();
        this.affectedAccountIds = affectedAccountIds == null
                ? List.of()
                : affectedAccountIds.stream()
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList();
    }

    public Long getId() { return id; }
    public TransactionType getType() { return type; }
    public BigDecimal getAmount() { return amount; }
    public TransactionStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public List<Long> getAffectedAccountIds() { return affectedAccountIds; }
}
