package com.minicbs.minicbs.operations.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OperationLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(OperationLogTest.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void setUp() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        appender.stop();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void infoAfterCommitLogsOnlyAfterSuccessfulCommitAndNotOnRollback() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();

        OperationLog.infoAfterCommit(logger, "test.operation", "committed", "entityId=7");

        assertTrue(appender.list.isEmpty());
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, synchronizations.size());
        synchronizations.get(0).afterCommit();

        assertEquals(1, appender.list.size());
        ILoggingEvent committed = appender.list.get(0);
        assertEquals(Level.INFO, committed.getLevel());
        assertEquals("operation=test.operation outcome=committed entityId=7", committed.getFormattedMessage());

        appender.list.clear();
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();

        OperationLog.infoAfterCommit(logger, "test.operation", "committed", "entityId=8");
        List<TransactionSynchronization> rollbackSynchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        rollbackSynchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertTrue(appender.list.isEmpty());

        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        OperationLog.infoAfterCommit(logger, "test.operation", "committed", "entityId=9");

        assertTrue(appender.list.isEmpty());
    }
}
