package com.minicbs.minicbs.account.repository;

import com.minicbs.minicbs.account.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @Query(value = "select nextval('account_number_seq')", nativeQuery = true)
    Long nextAccountNumberValue();
}
