package com.fraudguard.core.integration;

import com.fraudguard.core.security.ApiKeyGenerator;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import java.sql.SQLException;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class UserMigrationTest {

    private static final String PASSWORD_HASH = PasswordEncoderFactories.createDelegatingPasswordEncoder()
            .encode("Migration-Test-Password!");

    @Test
    void versionSixPreservesThirteenTransactionsCompaniesKeysAndEarlierMigrationHistory() {
        String url = testUrl();
        migrate(url, "5");
        JdbcTemplate jdbc = jdbc(url);
        for (int index = 0; index < 13; index++) {
            jdbc.update("""
                    INSERT INTO transactions(company_id, merchant_id, customer_id, amount, status)
                    VALUES (1, ?, 'legacy-customer', 100, 'APPROVED')
                    """, "legacy-" + index);
        }
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)",
                new ApiKeyGenerator().hash("migration-fixture-key"));
        var transactions = jdbc.queryForList("SELECT * FROM transactions ORDER BY id");
        var companies = jdbc.queryForList("SELECT * FROM companies ORDER BY id");
        var keys = jdbc.queryForList("SELECT * FROM company_api_keys ORDER BY id");
        var history = jdbc.queryForList("SELECT * FROM \"flyway_schema_history\" ORDER BY \"installed_rank\"");

        migrate(url, "6");

        assertEquals(13, transactions.size());
        assertEquals(transactions, jdbc.queryForList("SELECT * FROM transactions ORDER BY id"));
        assertEquals(companies, jdbc.queryForList("SELECT * FROM companies ORDER BY id"));
        assertEquals(keys, jdbc.queryForList("SELECT * FROM company_api_keys ORDER BY id"));
        assertEquals(history, jdbc.queryForList("""
                SELECT * FROM "flyway_schema_history"
                WHERE "version" IS NULL OR "version" <> '6' ORDER BY "installed_rank"
                """));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM app_users", Long.class));
    }

    @Test
    void databaseEnforcesUniqueEmailAcrossCompanies() {
        JdbcTemplate jdbc = migratedDatabase();
        insert(jdbc, 1L, "admin@example.com", PASSWORD_HASH, "ADMIN");

        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> insert(jdbc, 2L, "admin@example.com", PASSWORD_HASH, "ANALYST"));

        assertEquals("23505", sqlState(failure));
    }

    @Test
    void newUserIsActiveByDefaultAndStoresTextualRoleAndHash() {
        JdbcTemplate jdbc = migratedDatabase();
        insert(jdbc, 1L, "analyst@example.com", PASSWORD_HASH, "ANALYST");

        assertEquals(Boolean.TRUE, jdbc.queryForObject("SELECT active FROM app_users", Boolean.class));
        assertEquals("ANALYST", jdbc.queryForObject("SELECT role FROM app_users", String.class));
        assertEquals(PASSWORD_HASH, jdbc.queryForObject("SELECT password_hash FROM app_users", String.class));
    }

    @ParameterizedTest
    @MethodSource("invalidUsers")
    void databaseRejectsInvalidUsersEvenWhenJpaValidationIsBypassed(
            Long companyId, String email, String hash, String role, String expectedState) {
        JdbcTemplate jdbc = migratedDatabase();

        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> insert(jdbc, companyId, email, hash, role));

        assertEquals(expectedState, sqlState(failure));
    }

    private static Stream<Arguments> invalidUsers() {
        return Stream.of(
                Arguments.of(999999L, "user@example.com", PASSWORD_HASH, "ADMIN", "23506"),
                Arguments.of(null, "user@example.com", PASSWORD_HASH, "ADMIN", "23502"),
                Arguments.of(1L, "user@example.com", PASSWORD_HASH, null, "23502"),
                Arguments.of(1L, "user@example.com", PASSWORD_HASH, "SUPER_ADMIN", "23513"),
                Arguments.of(1L, "user@example.com", "plain-password", "ADMIN", "23513"),
                Arguments.of(1L, "user@example.com", null, "ADMIN", "23502"),
                Arguments.of(1L, "USER@example.com", PASSWORD_HASH, "ADMIN", "23513"),
                Arguments.of(1L, " user@example.com ", PASSWORD_HASH, "ADMIN", "23513"),
                Arguments.of(1L, " ", PASSWORD_HASH, "ADMIN", "23513"),
                Arguments.of(1L, null, PASSWORD_HASH, "ADMIN", "23502"));
    }

    private void insert(JdbcTemplate jdbc, Long companyId, String email, String hash, String role) {
        jdbc.update("INSERT INTO app_users(company_id, email, password_hash, role) VALUES (?, ?, ?, ?)",
                companyId, email, hash, role);
    }

    private String sqlState(DataIntegrityViolationException failure) {
        return assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState();
    }

    private JdbcTemplate migratedDatabase() {
        String url = testUrl();
        migrate(url, "6");
        return jdbc(url);
    }

    private void migrate(String url, String target) {
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
                .target(target).cleanDisabled(true).load().migrate();
    }

    private JdbcTemplate jdbc(String url) {
        return new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
    }

    private String testUrl() {
        return "jdbc:h2:mem:users_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    }
}
