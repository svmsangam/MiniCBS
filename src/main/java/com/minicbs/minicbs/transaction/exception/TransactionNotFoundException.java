package com.minicbs.minicbs.transaction.exception;

public class TransactionNotFoundException extends RuntimeException {

    public TransactionNotFoundException(Long transactionId) {
        super("Financial transaction " + transactionId + " was not found.");
    }
}
