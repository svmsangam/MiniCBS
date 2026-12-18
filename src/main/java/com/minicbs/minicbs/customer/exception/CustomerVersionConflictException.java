package com.minicbs.minicbs.customer.exception;

public class CustomerVersionConflictException extends RuntimeException {

    public CustomerVersionConflictException() {
        super("The customer profile has changed. Reload it and retry the update.");
    }
}
