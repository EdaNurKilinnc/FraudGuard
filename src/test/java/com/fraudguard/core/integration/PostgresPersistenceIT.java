package com.fraudguard.core.integration;

import com.fraudguard.core.entity.AppUser;
import com.fraudguard.core.entity.UserRole;
import com.fraudguard.core.repository.AppUserRepository;
import com.fraudguard.core.repository.CompanyRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@ActiveProfiles(value = "postgres-container", inheritProfiles = false)
@DirtiesContext
class PostgresPersistenceIT extends TransactionPersistenceTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:15.14-alpine")
            .withDatabaseName("fraudguard_test")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("spring.jpa.show-sql", () -> false);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private CompanyRepository companies;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void migrationsCreateNativeJsonbOnPostgres() {
        assertEquals("6", flyway.info().current().getVersion().getVersion());
        assertEquals("jsonb", jdbc.queryForObject("""
                SELECT data_type FROM information_schema.columns
                WHERE table_schema = 'public'
                    AND table_name = 'transactions' AND column_name = 'matched_rules'
                """, String.class));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void postgresEnforcesRiskScoreConstraint(int score) {
        DataIntegrityViolationException failure = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO transactions(company_id, merchant_id, customer_id, amount,
                            risk_score, assessment_version, matched_rules)
                        VALUES (1, 'test', 'test', 100, ?, 'rules-v1', CAST('[]' AS JSONB))
                        """, score));
        SQLException sqlFailure = assertInstanceOf(SQLException.class, failure.getMostSpecificCause());
        assertEquals("23514", sqlFailure.getSQLState());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void postgresPersistsUserAndEnforcesUniqueEmailAcrossCompanies(UserRole role) {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String hash = passwordEncoder.encode("Postgres-Test-Password!");
        AppUser saved = users.saveAndFlush(new AppUser(companies.getReferenceById(1L), email, hash, role));
        try {
            AppUser reloaded = users.findByEmailIgnoreCase(email.toUpperCase(java.util.Locale.ROOT)).orElseThrow();
            assertEquals(saved.getId(), reloaded.getId());
            assertEquals(1L, reloaded.getCompany().getId());
            assertEquals(role, reloaded.getRole());
            assertTrue(passwordEncoder.matches("Postgres-Test-Password!", reloaded.getPasswordHash()));
            assertEquals(role.name(), jdbc.queryForObject(
                    "SELECT role FROM app_users WHERE id = ?", String.class, saved.getId()));

            var failure = assertThrows(DataIntegrityViolationException.class,
                    () -> users.saveAndFlush(new AppUser(companies.getReferenceById(2L), email, hash, role)));
            assertEquals("23505", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
        } finally {
            users.deleteById(saved.getId());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUPER_ADMIN", "admin"})
    void postgresRejectsUnknownRoles(String role) {
        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO app_users(company_id, email, password_hash, role)
                        VALUES (1, 'invalid-role@example.com', ?, ?)
                        """, passwordEncoder.encode("Postgres-Test-Password!"), role));

        assertEquals("23514", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }

    @Test
    void postgresRejectsPlainTextPassword() {
        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO app_users(company_id, email, password_hash, role)
                        VALUES (1, 'invalid-password@example.com', 'plain-password', 'ANALYST')
                        """));

        assertEquals("23514", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }

    @Test
    void postgresRejectsUserForUnknownCompany() {
        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO app_users(company_id, email, password_hash, role)
                        VALUES (999999, 'invalid-company@example.com', ?, 'ANALYST')
                        """, passwordEncoder.encode("Postgres-Test-Password!")));

        assertEquals("23503", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }
}
