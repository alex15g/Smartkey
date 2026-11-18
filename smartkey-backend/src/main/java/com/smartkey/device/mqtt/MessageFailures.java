package com.smartkey.device.mqtt;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;

//decides if a failed inbound message is worth a redelivery
//only database and connection problems that go away by themselves are temporary,
//everything else would fail again in the same way and must not block the queue
final class MessageFailures {

    private static final int MAX_CAUSE_DEPTH = 20;

    private MessageFailures() {
    }

    static boolean isTransient(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (isTransientType(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isTransientType(Throwable failure) {
        if (failure instanceof TransientDataAccessException
                || failure instanceof RecoverableDataAccessException
                || failure instanceof DataAccessResourceFailureException
                || failure instanceof CannotCreateTransactionException
                || failure instanceof SQLTransientException
                || failure instanceof SQLRecoverableException) {
            return true;
        }
        return failure instanceof SQLException sql && isTransientSqlState(sql.getSQLState());
    }

    //08 connection, 40 serialization or deadlock, 53 resources, 57014 timeout, 57P0x server shutdown
    private static boolean isTransientSqlState(String state) {
        if (state == null) {
            return false;
        }
        return state.startsWith("08") || state.startsWith("40") || state.startsWith("53")
                || state.equals("57014") || state.startsWith("57P0");
    }
}
