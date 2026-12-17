package com.fraudguard.core.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IdempotencySchemaTest {
    private JdbcTemplate jdbc;
    private String url;
    private static final String HASH = "a".repeat(64);

    @BeforeEach
    void setUp() {
        url = "jdbc:h2:mem:idempotency_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        migrate("6");
    }

    private void migrate(String version) {
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
                .target(version).cleanDisabled(true).load().migrate();
    }

    private void ready() {
        migrate("7");
        jdbc.update("""
                INSERT INTO transactions(id, company_id, merchant_id, customer_id, amount, status)
                VALUES (1, 1, 'first', 'customer', 100, 'APPROVED'),
                       (2, 2, 'second', 'customer', 100, 'APPROVED')
                """);
    }

    private void claim(Long companyId, String key, String hash) {
        jdbc.update("INSERT INTO idempotency_records(company_id, request_key, request_hash) VALUES (?, ?, ?)",
                companyId, key, hash);
    }

    private void rejects(String state, Runnable action) {
        var failure = assertThrows(DataIntegrityViolationException.class, action::run);
        assertEquals(state, assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }

    @Test
    void migrationPreservesExistingDataHistoryAndIdentitySequences() {
        for (int i = 0; i < 13; i++) {
            jdbc.update("""
                    INSERT INTO transactions(company_id, merchant_id, customer_id, amount, status)
                    VALUES (1, ?, 'legacy', 100, 'APPROVED')
                    """, "legacy-" + i);
        }
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)", HASH);
        String passwordHash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode("Fixture-Password-2026!");
        jdbc.update("INSERT INTO app_users(company_id, email, password_hash, role) VALUES (1, 'fixture@example.com', ?, 'ADMIN')", passwordHash);
        var before = new LinkedHashMap<String, Object>();
        for (String table : new String[]{"transactions", "companies", "company_api_keys", "app_users"}) {
            before.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        var history = jdbc.queryForList("SELECT * FROM \"flyway_schema_history\" ORDER BY \"installed_rank\"");

        migrate("7");

        for (String table : before.keySet()) {
            assertEquals(before.get(table), jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        assertEquals(history, jdbc.queryForList("""
                SELECT * FROM "flyway_schema_history"
                WHERE "version" IS NULL OR "version" <> '7' ORDER BY "installed_rank"
                """));
        // GENERATED AS IDENTITY sequences are checked by inserting after migration.
        jdbc.update("INSERT INTO transactions(company_id, merchant_id, customer_id, amount) VALUES (1, 'next', 'legacy', 100)");
        assertEquals(14L, jdbc.queryForObject("SELECT id FROM transactions WHERE merchant_id='next'", Long.class));
        jdbc.update("INSERT INTO companies(name) VALUES ('next-company')");
        assertEquals(3L, jdbc.queryForObject("SELECT id FROM companies WHERE name='next-company'", Long.class));
        jdbc.update("INSERT INTO company_api_keys(company_id, key_hash) VALUES (1, ?)", "b".repeat(64));
        assertEquals(2L, jdbc.queryForObject("SELECT id FROM company_api_keys WHERE key_hash=?", Long.class, "b".repeat(64)));
        jdbc.update("INSERT INTO app_users(company_id, email, password_hash, role) VALUES (1, 'next@example.com', ?, 'ANALYST')", passwordHash);
        assertEquals(2L, jdbc.queryForObject("SELECT id FROM app_users WHERE email='next@example.com'", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_audit_events", Long.class));
    }

    @Test
    void duplicateKeyIsRejectedWithinOneCompany() {
        ready(); claim(1L, "order-1", HASH);
        rejects("23505", () -> claim(1L, "order-1", "b".repeat(64)));
    }

    @Test
    void sameKeyCanBelongToDifferentCompanies() {
        ready(); claim(1L, "order-1", HASH); claim(2L, "order-1", HASH);
        assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records", Long.class));
    }

    @Test
    void newClaimHasProcessingStateAndNoCompletedResult() {
        ready(); claim(1L, "order-1", HASH);
        assertEquals("PROCESSING", jdbc.queryForObject("SELECT status FROM idempotency_records", String.class));
        assertEquals(1L, jdbc.queryForObject("""
                SELECT COUNT(*) FROM idempotency_records WHERE transaction_id IS NULL
                AND response_status IS NULL AND response_body IS NULL AND completed_at IS NULL
                """, Long.class));
    }

    @Test
    void completionStoresResponseAndOnlyLinksOwnCompanyTransaction() {
        ready(); claim(1L, "order-1", HASH);
        jdbc.update("""
                UPDATE idempotency_records SET status='COMPLETED', transaction_id=1,
                response_status=200, response_body=CAST('{"id":1,"status":"APPROVED"}' AS JSON), completed_at=CURRENT_TIMESTAMP
                """);
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM idempotency_records", String.class));
        rejects("23506", () -> jdbc.update("UPDATE idempotency_records SET transaction_id=2"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "order 1", "order/1", "ğ"})
    void rejectsInvalidKeys(String key) {
        ready(); rejects(key == null ? "23502" : "23513", () -> claim(1L, key, HASH));
    }

    @Test
    void accepts128CharacterKeyAndRejects129() {
        ready(); claim(1L, "k".repeat(128), HASH);
        rejects("22001", () -> claim(1L, "k".repeat(129), HASH));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"plain-input", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
    void rejectsMalformedRequestHashes(String hash) {
        ready(); rejects(hash == null ? "23502" : "23513", () -> claim(1L, "order-1", hash));
    }

    @Test
    void rejectsClaimForUnknownCompany() {
        ready(); rejects("23506", () -> claim(999999L, "order-1", HASH));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "status='UNKNOWN'",
            "status='COMPLETED'",
            "transaction_id=1",
            "response_status=200",
            "response_body=CAST('{}' AS JSON)",
            "completed_at=CURRENT_TIMESTAMP",
            "status='COMPLETED', transaction_id=1, response_body=CAST('{}' AS JSON), completed_at=CURRENT_TIMESTAMP",
            "status='COMPLETED', transaction_id=1, response_status=500, response_body=CAST('{}' AS JSON), completed_at=CURRENT_TIMESTAMP",
            "status='COMPLETED', transaction_id=1, response_status=200, response_body=CAST('{}' AS JSON), completed_at=TIMESTAMP WITH TIME ZONE '2000-01-01 00:00:00+00'"
    })
    void rejectsInconsistentOrPrematureResults(String assignment) {
        ready(); claim(1L, "order-1", HASH);
        rejects("23513", () -> jdbc.update("UPDATE idempotency_records SET " + assignment));
    }

    @Test
    void auditAcceptsOneCreationEventAndRejectsDuplicate() {
        ready(); jdbc.update("INSERT INTO transaction_audit_events(company_id, transaction_id, event_type) VALUES (1, 1, 'TRANSACTION_CREATED')");
        rejects("23505", () -> jdbc.update("INSERT INTO transaction_audit_events(company_id, transaction_id, event_type) VALUES (1, 1, 'TRANSACTION_CREATED')"));
    }

    @Test
    void auditCannotReferenceAnotherCompanyTransaction() {
        ready(); rejects("23506", () -> jdbc.update("INSERT INTO transaction_audit_events(company_id, transaction_id, event_type) VALUES (1, 2, 'TRANSACTION_CREATED')"));
    }

    @Test
    void auditRejectsUnknownEventType() {
        ready(); rejects("23513", () -> jdbc.update("INSERT INTO transaction_audit_events(company_id, transaction_id, event_type) VALUES (1, 1, 'UNKNOWN')"));
    }
}
