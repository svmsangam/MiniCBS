package com.minicbs.minicbs.account.repository;

import com.minicbs.minicbs.account.entity.LedgerAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {
    Optional<LedgerAccount> findByAccountId(Long accountId);
    Optional<LedgerAccount> findByCode(String code);
}
