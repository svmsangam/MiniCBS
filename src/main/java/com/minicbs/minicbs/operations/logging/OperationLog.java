package com.minicbs.minicbs.operations.logging;

import org.slf4j.Logger;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Shared diagnostic logging conventions for business operations. Details must
 * contain only safe identifiers and status values, never request payloads,
 * credentials, customer contact data, full account numbers, idempotency keys,
 * or unnecessary financial amounts.
 */
public final class OperationLog {

    private OperationLog() {
    }

    public static void debug(Logger logger, String operation, String outcome, String details) {
        logger.debug("operation={} outcome={} {}", operation, outcome, details);
    }

    public static void warn(Logger logger, String operation, String outcome, String details) {
        logger.warn("operation={} outcome={} {}", operation, outcome, details);
    }

    public static void infoAfterCommit(Logger logger, String operation, String outcome, String details) {
        Runnable successLog = () ->
                logger.info("operation={} outcome={} {}", operation, outcome, details);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            successLog.run();
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    successLog.run();
                }
            });
        }
    }
}
