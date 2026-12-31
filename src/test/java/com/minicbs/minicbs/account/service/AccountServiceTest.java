package com.minicbs.minicbs.account.service;

import com.minicbs.minicbs.account.dto.AccountResponse;
import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.exception.AccountConflictException;
import com.minicbs.minicbs.account.exception.AccountNotFoundException;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.account.entity.LedgerAccount;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:15:30.123456Z");

    @Mock private AccountRepository accountRepository;
    @Mock private LedgerAccountRepository ledgerAccountRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private AuditService auditService;

    private AccountService accountService;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(accountRepository, ledgerAccountRepository, customerRepository,
                Clock.fixed(NOW, ZoneOffset.UTC), auditService);
    }

    @Test
    void createAssignsServerManagedIdentityStatusBalanceAndTimestamps() {
        Customer customer = customer(25L, CustomerStatus.ACTIVE);
        when(customerRepository.findByIdForUpdate(25L)).thenReturn(Optional.of(customer));
        when(accountRepository.nextAccountNumberValue()).thenReturn(7L);
        when(accountRepository.saveAndFlush(any(Account.class))).thenAnswer(invocation -> {
            Account saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 51L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        AccountResponse response = accountService.create(25L, AccountType.SAVINGS);

        assertEquals(51L, response.getId());
        assertEquals("ACC000000000007", response.getAccountNumber());
        assertEquals(25L, response.getCustomerId());
        assertEquals(AccountType.SAVINGS, response.getType());
        assertEquals(AccountStatus.ACTIVE, response.getStatus());
        assertEquals(new BigDecimal("0.00"), response.getBalance());
        assertEquals(NOW, response.getOpenedAt());
        assertEquals(NOW, response.getUpdatedAt());
        assertEquals(0L, response.getVersion());

        org.mockito.ArgumentCaptor<LedgerAccount> ledgerCaptor =
                org.mockito.ArgumentCaptor.forClass(LedgerAccount.class);
        verify(ledgerAccountRepository).saveAndFlush(ledgerCaptor.capture());
        LedgerAccount ledgerAccount = ledgerCaptor.getValue();
        assertEquals(51L, ledgerAccount.getAccount().getId());
        assertEquals("CUSTOMER-51", ledgerAccount.getCode());
        assertEquals(com.minicbs.minicbs.account.entity.LedgerAccountType.CUSTOMER,
                ledgerAccount.getAccountType());
        verify(auditService).record(AuditEventType.ACCOUNT_CREATED, AuditEntityType.ACCOUNT, 51L);
    }

    @Test
    void createPropagatesLedgerPersistenceFailureAfterAccountSave() {
        Customer customer = customer(25L, CustomerStatus.ACTIVE);
        when(customerRepository.findByIdForUpdate(25L)).thenReturn(Optional.of(customer));
        when(accountRepository.nextAccountNumberValue()).thenReturn(7L);
        when(accountRepository.saveAndFlush(any(Account.class))).thenAnswer(invocation -> {
            Account saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 51L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });
        when(ledgerAccountRepository.saveAndFlush(any(LedgerAccount.class)))
                .thenThrow(new IllegalStateException("ledger persistence failed"));

        assertThrows(IllegalStateException.class,
                () -> accountService.create(25L, AccountType.SAVINGS));

        verify(accountRepository).saveAndFlush(any(Account.class));
        verify(ledgerAccountRepository).saveAndFlush(any(LedgerAccount.class));
        verify(auditService, never()).record(any(), any(), any());
    }

    @Test
    void createRejectsInactiveCustomer() {
        when(customerRepository.findByIdForUpdate(25L))
                .thenReturn(Optional.of(customer(25L, CustomerStatus.INACTIVE)));

        assertThrows(AccountConflictException.class, () -> accountService.create(25L, AccountType.CURRENT));
        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(auditService, never()).record(any(), any(), any());
    }

    @Test
    void activateRejectsAccountWhenCustomerIsInactive() {
        Account account = account(51L, 25L, AccountStatus.SUSPENDED, 3L);
        when(accountRepository.findById(51L)).thenReturn(Optional.of(account));
        when(customerRepository.findByIdForUpdate(25L))
                .thenReturn(Optional.of(customer(25L, CustomerStatus.INACTIVE)));

        assertThrows(AccountConflictException.class,
                () -> accountService.changeStatus(51L, AccountStatus.ACTIVE, 3L));
        assertEquals(AccountStatus.SUSPENDED, account.getStatus());
        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(auditService, never()).record(any(), any(), any());
    }

    @Test
    void statusChangeUpdatesVersionedStateWithoutChangingBalance() {
        Account account = account(51L, 25L, AccountStatus.ACTIVE, 3L);
        when(accountRepository.findById(51L)).thenReturn(Optional.of(account));
        when(accountRepository.saveAndFlush(account)).thenAnswer(invocation -> {
            ReflectionTestUtils.setField(account, "version", 4L);
            return account;
        });

        AccountResponse response = accountService.changeStatus(51L, AccountStatus.SUSPENDED, 3L);

        assertEquals(AccountStatus.SUSPENDED, response.getStatus());
        assertEquals(new BigDecimal("120.50"), response.getBalance());
        assertEquals(NOW, response.getUpdatedAt());
        assertEquals(4L, response.getVersion());
        verify(auditService).record(AuditEventType.ACCOUNT_STATUS_UPDATED, AuditEntityType.ACCOUNT, 51L);
    }

    @Test
    void statusChangeRejectsStaleVersion() {
        Account account = account(51L, 25L, AccountStatus.ACTIVE, 3L);
        when(accountRepository.findById(51L)).thenReturn(Optional.of(account));

        assertThrows(AccountConflictException.class,
                () -> accountService.changeStatus(51L, AccountStatus.SUSPENDED, 2L));
        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(auditService, never()).record(any(), any(), any());
    }

    @Test
    void findBalanceReturnsTheStoredDecimalAmount() {
        when(accountRepository.findById(51L)).thenReturn(Optional.of(account(51L, 25L, AccountStatus.ACTIVE, 3L)));

        var response = accountService.findBalance(51L);

        assertEquals(51L, response.getAccountId());
        assertEquals(new BigDecimal("120.50"), response.getBalance());
    }

    @Test
    void lookupOfUnknownAccountThrowsAccountNotFound() {
        when(accountRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(AccountNotFoundException.class, () -> accountService.findById(99L));
    }

    private Customer customer(Long id, CustomerStatus status) {
        Customer customer = new Customer();
        ReflectionTestUtils.setField(customer, "id", id);
        customer.setStatus(status);
        return customer;
    }

    private Account account(Long id, Long customerId, AccountStatus status, Long version) {
        Customer customer = customer(customerId, CustomerStatus.ACTIVE);
        Account account = new Account();
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "version", version);
        account.setAccountNumber("ACC000000000051");
        account.setCustomer(customer);
        account.setType(AccountType.SAVINGS);
        account.setStatus(status);
        account.setBalance(new BigDecimal("120.50"));
        account.setOpenedAt(NOW.minusSeconds(60));
        account.setUpdatedAt(NOW.minusSeconds(60));
        return account;
    }
}
