package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

class CancellationAcceptanceMigrationIntegrationTest {

    @Test
    void v18PreservesHistoricalRowsAndEnforcesCompleteAcceptanceSnapshotsForNewRows() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(),
                    postgres.getUsername(), postgres.getPassword());
            String schema = "cancellation_v18";
            Flyway v17 = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .schemas(schema).defaultSchema(schema).target(MigrationVersion.fromVersion("17")).load();
            v17.migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            UUID ownerId = UUID.randomUUID();
            UUID propertyId = UUID.randomUUID();
            UUID cabinId = UUID.randomUUID();
            jdbc.update("insert into " + schema + ".users (id, email, password_hash, user_role) "
                    + "values (?, ?, ?, 'OWNER')", ownerId, "owner@example.test", "test-hash");
            jdbc.update("insert into " + schema + ".properties (id, owner_id, name, slug) values (?, ?, ?, ?)",
                    propertyId, ownerId, "Test property", "test-property-" + propertyId.toString().substring(0, 8));
            jdbc.update("insert into " + schema + ".cabins (id, name, capacity, property_id) values (?, ?, 2, ?)",
                    cabinId, "Test cabin", propertyId);

            UUID historicalId = UUID.randomUUID();
            insertReservation(jdbc, schema, historicalId, cabinId, Timestamp.from(Instant.now()),
                    "cancel-v1", "accepted policy", true, null);

            Flyway latest = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .schemas(schema).defaultSchema(schema).load();
            latest.migrate();
            assertThat(latest.info().pending()).isEmpty();
            assertThat(jdbc.queryForObject("select accepted_cancellation_deadline_hours from " + schema
                    + ".reservations where id = ?", Integer.class, historicalId)).isNull();

            insertReservation(jdbc, schema, UUID.randomUUID(), cabinId, null, null, null, null, null);
            insertReservation(jdbc, schema, UUID.randomUUID(), cabinId, Timestamp.from(Instant.now()),
                    "cancel-v1", "accepted policy", true, 0);

            assertThatThrownBy(() -> insertReservation(jdbc, schema, UUID.randomUUID(), cabinId,
                    Timestamp.from(Instant.now()), "cancel-v1", null, true, 24))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> insertReservation(jdbc, schema, UUID.randomUUID(), cabinId,
                    Timestamp.from(Instant.now()), "cancel-v1", "accepted policy", true, null))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> insertReservation(jdbc, schema, UUID.randomUUID(), cabinId,
                    Timestamp.from(Instant.now()), "cancel-v1", "accepted policy", true, -1))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private void insertReservation(JdbcTemplate jdbc, String schema, UUID reservationId, UUID cabinId,
                                   Timestamp acceptedAt, String version, String snapshot,
                                   Boolean guestCancellationEnabled, Integer deadlineHours) {
        jdbc.update("""
                insert into %s.reservations (id, cabin_id, guest_name, guest_email, guest_count,
                    check_in_at, check_out_at, status, source, cancellation_accepted_at,
                    accepted_cancellation_version, accepted_cancellation_snapshot,
                    accepted_guest_cancellation_enabled, accepted_cancellation_deadline_hours)
                values (?, ?, 'Test guest', 'guest@example.test', 1, now(), now() + interval '1 day',
                    'CANCELLED', 'MANUAL', ?, ?, ?, ?, ?)
                """.formatted(schema), reservationId, cabinId, acceptedAt, version, snapshot,
                guestCancellationEnabled, deadlineHours);
    }
}
