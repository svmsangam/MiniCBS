package com.minicbs.minicbs.transaction.repository;

import com.minicbs.minicbs.transaction.entity.FinancialTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FinancialTransactionRepository extends JpaRepository<FinancialTransaction, Long> {
    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);

    boolean existsByReversesId(Long transactionId);

    @Query(
            value = """
                    select tx from FinancialTransaction tx
                    where exists (
                        select 1 from LedgerEntry entry
                        where entry.transaction = tx
                          and entry.ledgerAccount.account.id = :accountId
                    )
                    order by tx.createdAt desc, tx.id desc
                    """,
            countQuery = """
                    select count(tx) from FinancialTransaction tx
                    where exists (
                        select 1 from LedgerEntry entry
                        where entry.transaction = tx
                          and entry.ledgerAccount.account.id = :accountId
                    )
                    """
    )
    Page<FinancialTransaction> findAccountHistory(@Param("accountId") Long accountId, Pageable pageable);

    @Query("""
            select distinct ledgerAccount.account.id from LedgerEntry entry
            join entry.ledgerAccount ledgerAccount
            where entry.transaction.id = :transactionId
              and ledgerAccount.account is not null
            order by ledgerAccount.account.id asc
            """)
    List<Long> findAffectedAccountIds(@Param("transactionId") Long transactionId);

    @Query("""
            select distinct entry.transaction.id as transactionId,
                   ledgerAccount.account.id as accountId
            from LedgerEntry entry
            join entry.ledgerAccount ledgerAccount
            where entry.transaction.id in :transactionIds
              and ledgerAccount.account is not null
            order by entry.transaction.id asc, ledgerAccount.account.id asc
            """)
    List<TransactionAccountProjection> findAffectedAccounts(
            @Param("transactionIds") Collection<Long> transactionIds);

    interface TransactionAccountProjection {
        Long getTransactionId();
        Long getAccountId();
    }
}
