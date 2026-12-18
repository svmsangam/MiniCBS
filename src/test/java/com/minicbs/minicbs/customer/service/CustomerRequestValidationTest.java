package com.minicbs.minicbs.customer.service;

import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsOptionalProfileFieldsAndMaximumLengths() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        request.setFirstName("F".repeat(100));
        request.setMiddleName("M".repeat(100));
        request.setLastName("L".repeat(100));
        request.setAddress("A".repeat(500));
        request.setEmail("e".repeat(64) + "@" + "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(61));
        request.setPhoneNumber("1".repeat(32));

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void rejectsInvalidRequiredAndOptionalFields() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        request.setFirstName(" ");
        request.setLastName("Customer");
        request.setEmail("not-an-email");
        request.setAddress("A".repeat(501));

        assertFalse(validator.validate(request).isEmpty());
    }

    @Test
    void rejectsEveryFieldAboveItsMaximumLength() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        request.setFirstName("F".repeat(101));
        request.setMiddleName("M".repeat(101));
        request.setLastName("L".repeat(101));
        request.setAddress("A".repeat(501));
        request.setEmail("x".repeat(255));
        request.setPhoneNumber("1".repeat(33));

        assertFalse(validator.validate(request).isEmpty());
    }

    @Test
    void acceptsOmittedOptionalFieldsAndRejectsMissingNames() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        assertFalse(validator.validate(request).isEmpty());

        request.setFirstName("Alex");
        request.setLastName("Morgan");
        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void updateRequiresAValidStatusAndNonnegativeVersion() {
        UpdateCustomerRequest request = new UpdateCustomerRequest();
        request.setFirstName("Taylor");
        request.setLastName("Morgan");
        request.setStatus(CustomerStatus.INACTIVE);
        request.setVersion(0L);
        assertTrue(validator.validate(request).isEmpty());

        request.setVersion(-1L);
        assertFalse(validator.validate(request).isEmpty());
    }
}
