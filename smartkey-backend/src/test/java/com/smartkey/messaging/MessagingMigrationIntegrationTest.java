package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

class MessagingMigrationIntegrationTest {

    @Test
    void initializesFreshSchemaAndUpgradesExistingV15SchemaWithoutLosingRows() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(),
                    postgres.getUsername(), postgres.getPassword());

            Flyway fresh = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .schemas("messaging_fresh").defaultSchema("messaging_fresh").load();
            fresh.migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            assertThat(jdbc.queryForObject("""
                    select count(*) from information_schema.tables
                    where table_schema = 'messaging_fresh' and table_name = 'guest_messages'
                    """, Integer.class)).isEqualTo(1);

            Flyway upgrade = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .schemas("messaging_upgrade").defaultSchema("messaging_upgrade")
                    .target(MigrationVersion.fromVersion("15")).load();
            upgrade.migrate();
            jdbc.update("insert into messaging_upgrade.users (id, email, password_hash, user_role) "
                    + "values (gen_random_uuid(), 'owner@example.test', 'test-hash', 'OWNER')");
            assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("15");

            Flyway fromV15 = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .schemas("messaging_upgrade").defaultSchema("messaging_upgrade").load();
            fromV15.migrate();

            assertThat(fromV15.info().current().getVersion().getVersion()).isEqualTo("16");
            assertThat(jdbc.queryForObject("select count(*) from messaging_upgrade.users where email = ?",
                    Integer.class, "owner@example.test")).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    select count(*) from information_schema.columns
                    where table_schema = 'messaging_upgrade' and table_name = 'guest_messages'
                      and column_name in ('encrypted_payload', 'status', 'scheduled_at')
                    """, Integer.class)).isEqualTo(3);
        }
    }
}
