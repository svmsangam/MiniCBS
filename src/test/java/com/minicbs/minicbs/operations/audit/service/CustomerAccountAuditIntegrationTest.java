package com.minicbs.minicbs.operations.audit.service;

import com.minicbs.minicbs.account.dto.AccountResponse;
import com.minicbs.minicbs.account.entity.AccountStatus;
import com.minicbs.minicbs.account.entity.AccountType;
import com.minicbs.minicbs.account.exception.AccountConflictException;
import com.minicbs.minicbs.account.service.AccountService;
import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.CustomerResponse;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.exception.CustomerNotFoundException;
import com.minicbs.minicbs.customer.exception.CustomerVersionConflictException;
import com.minicbs.minicbs.customer.service.CustomerService;
import com.minicbs.minicbs.operations.CorrelationIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class CustomerAccountAuditIntegrationTest {

    private static final String MDC_KEY = CorrelationIdFilter.CORRELATION_ID_MDC_KEY;

    @Autowired private CustomerService customerService;
    @Autowired private AccountService accountService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String correlationId;
    private String customerFirstName;
    private List<Long> createdCustomerIds;
    private List<Long> createdAccountIds;

    @BeforeEach
    void setUp() {
        correlationId = "customer-account-audit-" + UUID.randomUUID();
        customerFirstName = "AuditCustomer" + UUID.randomUUID();
        createdCustomerIds = new ArrayList<>();
        createdAccountIds = new ArrayList<>();
        MDC.put(MDC_KEY, correlationId);
        removeAuditFailureTrigger();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        removeAuditFailureTrigger();
        for (Long accountId : createdAccountIds) {
            jdbcTemplate.update("DELETE FROM ledger_accounts WHERE account_id = ?", accountId);
            jdbcTemplate.update("DELETE FROM accounts WHERE id = ?", accountId);
        }
        for (Long customerId : createdCustomerIds) {
            jdbcTemplate.update("DELETE FROM customers WHERE id = ?", customerId);
        }
        jdbcTemplate.update("DELETE FROM customers WHERE first_name = ?", customerFirstName);
        jdbcTemplate.update("DELETE FROM audit_events WHERE correlation_id = ?", correlationId);
    }

    @Test
    void customerRegistrationRecordsOneCustomerRegisteredEvent() {
        CustomerResponse customer = registerCustomer();

        List<Map<String, Object>> rows = auditRows("CUSTOMER", customer.getId());
        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("CUSTOMER_REGISTERED", row.get("event_type"));
        assertEquals("CUSTOMER", row.get("entity_type"));
        assertEquals(customer.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
    }

    @Test
    void customerProfileOnlyUpdateRecordsExactlyOneCustomerUpdatedEvent() {
        CustomerResponse customer = registerCustomer();
        UpdateCustomerRequest request = updateRequest(customer, "UpdatedProfile", customer.getStatus(),
                customer.getVersion());

        CustomerResponse updated = customerService.update(customer.getId(), request);

        assertEquals("UpdatedProfile", updated.getFirstName());
        assertEquals(CustomerStatus.ACTIVE, updated.getStatus());
        assertEquals(List.of("CUSTOMER_REGISTERED", "CUSTOMER_UPDATED"),
                eventTypes(auditRows("CUSTOMER", customer.getId())));
    }

    @Test
    void customerStatusOnlyUpdateRecordsExactlyOneCustomerUpdatedEvent() {
        CustomerResponse customer = registerCustomer();
        UpdateCustomerRequest request = updateRequest(customer, customer.getFirstName(), CustomerStatus.INACTIVE,
                customer.getVersion());

        CustomerResponse updated = customerService.update(customer.getId(), request);

        assertEquals(customer.getFirstName(), updated.getFirstName());
        assertEquals(CustomerStatus.INACTIVE, updated.getStatus());
        assertEquals(List.of("CUSTOMER_REGISTERED", "CUSTOMER_UPDATED"),
                eventTypes(auditRows("CUSTOMER", customer.getId())));
    }

    @Test
    void accountCreationRecordsOneAccountCreatedEvent() {
        CustomerResponse customer = registerCustomer();

        AccountResponse account = createAccount(customer.getId(), AccountType.SAVINGS);

        List<Map<String, Object>> rows = auditRows("ACCOUNT", account.getId());
        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("ACCOUNT_CREATED", row.get("event_type"));
        assertEquals("ACCOUNT", row.get("entity_type"));
        assertEquals(account.getId(), ((Number) row.get("entity_reference")).longValue());
        assertEquals(correlationId, row.get("correlation_id"));
        assertNull(row.get("actor_reference"));
        assertNotNull(row.get("occurred_at"));
        assertEquals(1L, countLedgerAccounts(account.getId()));
    }

    @Test
    void accountStatusUpdateRecordsExactlyOneAccountStatusUpdatedEvent() {
        CustomerResponse customer = registerCustomer();
        AccountResponse account = createAccount(customer.getId(), AccountType.CURRENT);

        AccountResponse updated = accountService.changeStatus(
                account.getId(), AccountStatus.SUSPENDED, account.getVersion());

        assertEquals(AccountStatus.SUSPENDED, updated.getStatus());
        assertEquals(List.of("ACCOUNT_CREATED", "ACCOUNT_STATUS_UPDATED"),
                eventTypes(auditRows("ACCOUNT", account.getId())));
    }

    @Test
    void readsAndRejectedMutationsCreateNoAuditEvents() {
        CustomerResponse customer = registerCustomer();
        AccountResponse account = createAccount(customer.getId(), AccountType.SAVINGS);
        long auditCountBefore = countAuditEventsForCorrelation();

        customerService.findById(customer.getId());
        accountService.findById(account.getId());
        accountService.findBalance(account.getId());
        assertEquals(auditCountBefore, countAuditEventsForCorrelation());

        assertThrows(CustomerVersionConflictException.class, () ->
                customerService.update(customer.getId(), updateRequest(
                        customer, customer.getFirstName(), customer.getStatus(), customer.getVersion() + 1)));
        assertThrows(AccountConflictException.class, () ->
                accountService.changeStatus(account.getId(), AccountStatus.SUSPENDED, account.getVersion() + 1));
        assertThrows(CustomerNotFoundException.class, () ->
                accountService.create(Long.MAX_VALUE, AccountType.SAVINGS));
        assertEquals(auditCountBefore, countAuditEventsForCorrelation());
        assertEquals(List.of("CUSTOMER_REGISTERED"), eventTypes(auditRows("CUSTOMER", customer.getId())));
        assertEquals(List.of("ACCOUNT_CREATED"), eventTypes(auditRows("ACCOUNT", account.getId())));
    }

    @Test
    void auditInsertFailureRollsBackCustomerRegistration() {
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, this::registerCustomer);

        assertEquals(0L, countCustomersByFirstName(customerFirstName));
        assertEquals(0L, countAuditEventsForCorrelation());
    }

    @Test
    void auditInsertFailureRollsBackCustomerUpdate() {
        CustomerResponse customer = registerCustomer();
        long auditCountBefore = countAuditEventsForCorrelation();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () -> customerService.update(
                customer.getId(), updateRequest(customer, "RolledBackName", CustomerStatus.INACTIVE,
                        customer.getVersion())));

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT first_name, status, version FROM customers WHERE id = ?", customer.getId());
        assertEquals(customerFirstName, stored.get("first_name"));
        assertEquals("ACTIVE", stored.get("status"));
        assertEquals(0L, ((Number) stored.get("version")).longValue());
        assertEquals(auditCountBefore, countAuditEventsForCorrelation());
        assertEquals(List.of("CUSTOMER_REGISTERED"), eventTypes(auditRows("CUSTOMER", customer.getId())));
    }

    @Test
    void auditInsertFailureRollsBackAccountCreationAndLedgerMapping() {
        CustomerResponse customer = registerCustomer();
        long auditCountBefore = countAuditEventsForCorrelation();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                accountService.create(customer.getId(), AccountType.SAVINGS));

        assertEquals(0L, countAccountsForCustomer(customer.getId()));
        assertEquals(0L, countLedgerAccountsForCustomer(customer.getId()));
        assertEquals(auditCountBefore, countAuditEventsForCorrelation());
    }

    @Test
    void auditInsertFailureRollsBackAccountStatusUpdate() {
        CustomerResponse customer = registerCustomer();
        AccountResponse account = createAccount(customer.getId(), AccountType.SAVINGS);
        long auditCountBefore = countAuditEventsForCorrelation();
        installAuditFailureTrigger();

        assertThrows(DataIntegrityViolationException.class, () ->
                accountService.changeStatus(account.getId(), AccountStatus.SUSPENDED, account.getVersion()));

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT status, version FROM accounts WHERE id = ?", account.getId());
        assertEquals("ACTIVE", stored.get("status"));
        assertEquals(0L, ((Number) stored.get("version")).longValue());
        assertEquals(auditCountBefore, countAuditEventsForCorrelation());
        assertEquals(List.of("ACCOUNT_CREATED"), eventTypes(auditRows("ACCOUNT", account.getId())));
    }

    private CustomerResponse registerCustomer() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        request.setFirstName(customerFirstName);
        request.setLastName("Audit");
        CustomerResponse customer = customerService.register(request);
        createdCustomerIds.add(customer.getId());
        return customer;
    }

    private AccountResponse createAccount(Long customerId, AccountType type) {
        AccountResponse account = accountService.create(customerId, type);
        createdAccountIds.add(account.getId());
        return account;
    }

    private UpdateCustomerRequest updateRequest(CustomerResponse customer, String firstName,
                                                CustomerStatus status, Long version) {
        UpdateCustomerRequest request = new UpdateCustomerRequest();
        request.setFirstName(firstName);
        request.setLastName(customer.getLastName());
        request.setAddress(customer.getAddress());
        request.setEmail(customer.getEmail());
        request.setPhoneNumber(customer.getPhoneNumber());
        request.setStatus(status);
        request.setVersion(version);
        return request;
    }

    private List<Map<String, Object>> auditRows(String entityType, Long entityReference) {
        return jdbcTemplate.queryForList("""
                SELECT event_type, entity_type, entity_reference, occurred_at, actor_reference, correlation_id
                FROM audit_events
                WHERE entity_type = ? AND entity_reference = ?
                ORDER BY id
                """, entityType, entityReference);
    }

    private List<String> eventTypes(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> (String) row.get("event_type")).toList();
    }

    private long countAuditEventsForCorrelation() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_events WHERE correlation_id = ?", Long.class, correlationId);
        return count == null ? 0L : count;
    }

    private long countCustomersByFirstName(String firstName) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM customers WHERE first_name = ?", Long.class, firstName);
        return count == null ? 0L : count;
    }

    private long countAccountsForCustomer(Long customerId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM accounts WHERE customer_id = ?", Long.class, customerId);
        return count == null ? 0L : count;
    }

    private long countLedgerAccountsForCustomer(Long customerId) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM ledger_accounts la
                JOIN accounts a ON a.id = la.account_id
                WHERE a.customer_id = ?
                """, Long.class, customerId);
        return count == null ? 0L : count;
    }

    private long countLedgerAccounts(Long accountId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM ledger_accounts WHERE account_id = ?", Long.class, accountId);
        return count == null ? 0L : count;
    }

    private void installAuditFailureTrigger() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION minicbs_fail_customer_account_audit_event_insert()
                RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.correlation_id = '%s' THEN
                        RAISE EXCEPTION 'forced customer or account audit event insert failure'
                            USING ERRCODE = '23514';
                    END IF;
                    RETURN NEW;
                END $$
                """.formatted(correlationId.replace("'", "''")));
        jdbcTemplate.execute("""
                CREATE TRIGGER tr_fail_customer_account_audit_event_insert
                BEFORE INSERT ON audit_events
                FOR EACH ROW EXECUTE FUNCTION minicbs_fail_customer_account_audit_event_insert()
                """);
    }

    private void removeAuditFailureTrigger() {
        jdbcTemplate.execute(
                "DROP TRIGGER IF EXISTS tr_fail_customer_account_audit_event_insert ON audit_events");
        jdbcTemplate.execute(
                "DROP FUNCTION IF EXISTS minicbs_fail_customer_account_audit_event_insert()");
    }
}
