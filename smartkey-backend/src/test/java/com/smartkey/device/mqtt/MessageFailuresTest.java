package com.smartkey.device.mqtt;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;

import com.fasterxml.jackson.core.JsonParseException;

class MessageFailuresTest {

    @Test
    void databaseOutagesAndTimeoutsAreTemporary() {
        assertThat(MessageFailures.isTransient(new CannotGetJdbcConnectionException("no connection"))).isTrue();
        assertThat(MessageFailures.isTransient(new CannotCreateTransactionException("database down"))).isTrue();
        assertThat(MessageFailures.isTransient(new QueryTimeoutException("slow"))).isTrue();
        assertThat(MessageFailures.isTransient(new CannotAcquireLockException("deadlock"))).isTrue();
        assertThat(MessageFailures.isTransient(new SQLTransientConnectionException("pool exhausted"))).isTrue();
    }

    @Test
    void temporaryCauseIsFoundInsideAWrapper() {
        RuntimeException wrapped = new IllegalStateException("handler failed",
                new RuntimeException(new SQLException("connection reset", "08006")));

        assertThat(MessageFailures.isTransient(wrapped)).isTrue();
    }

    @Test
    void serializationAndShutdownSqlStatesAreTemporary() {
        assertThat(MessageFailures.isTransient(new RuntimeException(new SQLException("retry", "40001")))).isTrue();
        assertThat(MessageFailures.isTransient(new RuntimeException(new SQLException("shutdown", "57P01")))).isTrue();
        assertThat(MessageFailures.isTransient(new RuntimeException(new SQLException("timeout", "57014")))).isTrue();
    }

    @Test
    void programmingAndValidationErrorsArePermanent() {
        assertThat(MessageFailures.isTransient(new NullPointerException("event is null"))).isFalse();
        assertThat(MessageFailures.isTransient(new IllegalArgumentException("unknown mode"))).isFalse();
        assertThat(MessageFailures.isTransient(new DataIntegrityViolationException("value too long"))).isFalse();
        assertThat(MessageFailures.isTransient(new RuntimeException(new SQLException("bad data", "22001")))).isFalse();
        assertThat(MessageFailures.isTransient(new RuntimeException(new JsonParseException(null, "bad json")))).isFalse();
        assertThat(MessageFailures.isTransient(new RuntimeException(new SQLException("no state")))).isFalse();
    }

    @Test
    void selfReferencingCauseDoesNotLoop() {
        RuntimeException failure = new RuntimeException("first");
        RuntimeException second = new RuntimeException("second", failure);
        failure.initCause(second);

        assertThat(MessageFailures.isTransient(failure)).isFalse();
    }
}
