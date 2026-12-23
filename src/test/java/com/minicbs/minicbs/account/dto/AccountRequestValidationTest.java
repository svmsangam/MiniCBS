package com.minicbs.minicbs.account.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountRequestValidationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void accountCreationRequestAcceptsOnlyCustomerAndType() throws Exception {
        CreateAccountRequest request = objectMapper.readValue(
                "{\"customerId\":12,\"type\":\"SAVINGS\"}", CreateAccountRequest.class);

        assertEquals(12L, request.getCustomerId());
        assertEquals("SAVINGS", request.getType().name());
    }

    @Test
    void accountCreationRejectsServerManagedAndCurrencyProperties() {
        for (String property : new String[]{"accountNumber", "status", "balance", "openedAt", "updatedAt", "version", "currency"}) {
            String json = "{\"customerId\":12,\"type\":\"SAVINGS\",\"" + property + "\":\"value\"}";
            assertThrows(Exception.class,
                    () -> objectMapper.readValue(json, CreateAccountRequest.class), property);
        }
    }

    @Test
    void statusRequestRejectsUnrelatedAccountFields() {
        assertThrows(Exception.class, () -> objectMapper.readValue(
                "{\"status\":\"SUSPENDED\",\"version\":0,\"balance\":100}",
                ChangeAccountStatusRequest.class));
    }

    @Test
    void createRequestRequiresPositiveCustomerIdAndAccountType() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        CreateAccountRequest request = new CreateAccountRequest();
        request.setCustomerId(0L);

        var violations = validator.validate(request);

        assertEquals(2, violations.size());
        assertTrue(violations.stream().anyMatch(violation -> violation.getPropertyPath().toString().equals("customerId")));
        assertTrue(violations.stream().anyMatch(violation -> violation.getPropertyPath().toString().equals("type")));
    }
}
