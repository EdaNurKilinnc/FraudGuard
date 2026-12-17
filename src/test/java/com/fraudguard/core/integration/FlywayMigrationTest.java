package com.fraudguard.core.integration;

import com.fraudguard.core.security.ApiKeyGenerator;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlywayMigrationTest {

    @Test
    void freshDatabaseMigratesToVersionSeven() throws Exception {
        String url = testUrl();
        Flyway flyway = flyway(url);
        flyway.migrate();

        assertEquals("7", flyway.info().current().getVersion().getVersion());
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var result = connection.createStatement().executeQuery("SELECT COUNT(*) FROM transactions")) {
            assertTrue(result.next());
            assertEquals(0, result.getInt(1));
        }
    }

    @Test
    void explicitBaselinePreservesLegacyRowsWithoutInventingAssessments() throws Exception {
        String url = testUrl();
        try (var connection = DriverManager.getConnection(url, "sa", "")) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V1__create_transactions.sql"));
            connection.createStatement().executeUpdate("""
                    INSERT INTO transactions(merchant_id, customer_id, amount, status)
                    VALUES ('legacy', 'customer', 0, 'APPROVED')
                    """);
        }
        Flyway flyway = flyway(url);
        // A populated schema requires an explicit adoption decision.
        assertThrows(FlywayException.class, flyway::migrate);
        flyway.baseline();
        flyway.migrate();

        try (var connection = DriverManager.getConnection(url, "sa", "");
             var result = connection.createStatement().executeQuery(
                     "SELECT amount, status, risk_score, assessment_version, matched_rules, company_id FROM transactions")) {
            assertTrue(result.next());
            assertEquals(0, result.getBigDecimal("amount").signum());
            assertEquals("APPROVED", result.getString("status"));
            assertNull(result.getObject("risk_score"));
            assertNull(result.getString("assessment_version"));
            assertNull(result.getObject("matched_rules"));
            assertEquals(1L, result.getLong("company_id"));
            assertFalse(result.next());
        }
    }

    @Test
    void databaseRejectsPartiallyWrittenAssessment() throws Exception {
        String url = testUrl();
        flyway(url).migrate();
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.executeUpdate("""
                    INSERT INTO transactions(company_id, merchant_id, customer_id, amount, risk_score)
                    VALUES (1, 'test', 'customer', 100, 10)
                    """));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void databaseRejectsOutOfRangeScoresEvenWithCompleteMetadata(int score) throws Exception {
        String url = testUrl();
        flyway(url).migrate();
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.prepareStatement("""
                     INSERT INTO transactions(company_id, merchant_id, customer_id, amount,
                         risk_score, assessment_version, matched_rules)
                     VALUES (1, 'test', 'customer', 100, ?, 'rules-v1', CAST('[]' AS JSON))
                     """)) {
            statement.setInt(1, score);
            SQLException failure = assertThrows(SQLException.class, statement::executeUpdate);
            assertEquals("23513", failure.getSQLState());
        }
    }

    @Test
    void apiKeyMigrationPreservesExistingTransactionsAndCompanies() {
        String url = testUrl();
        Flyway.configure().dataSource(url, "sa", "")
                .locations("classpath:db/migration").target("4")
                .cleanDisabled(true).load().migrate();
        JdbcTemplate jdbc = jdbc(url);
        for (int index = 0; index < 13; index++) {
            jdbc.update("""
                    INSERT INTO transactions(company_id, merchant_id, customer_id, amount,
                        transaction_date, status)
                    VALUES (1, ?, 'legacy-customer', 100, TIMESTAMP '2026-12-01 12:00:00', 'APPROVED')
                    """, "legacy-" + index);
        }
        var transactionsBefore = jdbc.queryForList("SELECT * FROM transactions ORDER BY id");
        var companiesBefore = jdbc.queryForList("SELECT * FROM companies ORDER BY id");

        Flyway migration = Flyway.configure().dataSource(url, "sa", "")
                .locations("classpath:db/migration").target("5")
                .cleanDisabled(true).load();
        migration.migrate();

        assertEquals("5", migration.info().current().getVersion().getVersion());
        assertEquals(transactionsBefore, jdbc.queryForList("SELECT * FROM transactions ORDER BY id"));
        assertEquals(companiesBefore, jdbc.queryForList("SELECT * FROM companies ORDER BY id"));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM company_api_keys", Long.class));
    }

    @Test
    void storesKeyDigestWithItsCompanyAndActiveDefault() {
        JdbcTemplate jdbc = migratedDatabase();
        ApiKeyGenerator generator = new ApiKeyGenerator();
        String rawKey = generator.generate();
        String hash = generator.hash(rawKey);

        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)", hash);

        String storedHash = jdbc.queryForObject("SELECT key_hash FROM company_api_keys", String.class);
        assertEquals(1L, jdbc.queryForObject("SELECT company_id FROM company_api_keys", Long.class));
        assertEquals(hash, storedHash);
        assertNotEquals(rawKey, storedHash);
        assertEquals(Boolean.TRUE, jdbc.queryForObject("SELECT active FROM company_api_keys", Boolean.class));
    }

    @Test
    void allowsDistinctKeysForTheSameCompany() {
        JdbcTemplate jdbc = migratedDatabase();
        ApiKeyGenerator generator = new ApiKeyGenerator();
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)",
                generator.hash("first-test-key"));
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)",
                generator.hash("second-test-key"));

        assertEquals(2L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM company_api_keys WHERE company_id = 1", Long.class));
    }

    @Test
    void rejectsTheSameDigestForAnotherCompany() {
        JdbcTemplate jdbc = migratedDatabase();
        String hash = new ApiKeyGenerator().hash("shared-test-key");
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)", hash);

        var failure = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (2, ?)", hash));

        assertEquals("23505", ((SQLException) failure.getMostSpecificCause()).getSQLState());
    }

    @Test
    void rejectsApiKeyForUnknownCompany() {
        JdbcTemplate jdbc = migratedDatabase();
        String hash = new ApiKeyGenerator().hash("test-key");

        var failure = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (999999, ?)", hash));

        assertEquals("23506", ((SQLException) failure.getMostSpecificCause()).getSQLState());
    }

    @ParameterizedTest
    @MethodSource("invalidApiKeyHashes")
    void rejectsMissingOrMalformedApiKeyHash(String hash) {
        JdbcTemplate jdbc = migratedDatabase();

        var failure = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)", hash));

        assertEquals(hash == null ? "23502" : "23513",
                ((SQLException) failure.getMostSpecificCause()).getSQLState());
    }

    private static Stream<String> invalidApiKeyHashes() {
        return Stream.of(null, "", "fg_not_a_hash", "g".repeat(64), "A".repeat(64), "a".repeat(63));
    }

    private JdbcTemplate migratedDatabase() {
        String url = testUrl();
        flyway(url).migrate();
        return jdbc(url);
    }

    private JdbcTemplate jdbc(String url) {
        return new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
    }

    private Flyway flyway(String url) {
        return Flyway.configure().dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .baselineVersion("1").baselineOnMigrate(false).cleanDisabled(true).load();
    }

    private String testUrl() {
        return "jdbc:h2:mem:migration_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    }
}
