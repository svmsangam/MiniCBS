package com.minicbs.minicbs.transaction.repository;

import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FinancialTransactionRepository extends JpaRepository<FinancialTransaction, Long> {
    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);
}
