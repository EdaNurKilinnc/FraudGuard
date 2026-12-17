package com.fraudguard.core.integration;

import com.fraudguard.core.entity.AppUser;
import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.UserRole;
import com.fraudguard.core.repository.AppUserRepository;
import com.fraudguard.core.repository.CompanyRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserPersistenceTest {

    @Autowired
    private AppUserRepository users;

    @Autowired
    private CompanyRepository companies;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    private Company company;
    private String passwordHash;

    @BeforeEach
    void setUp() {
        company = companies.saveAndFlush(new Company("Kullanıcı Test Firması"));
        passwordHash = passwordEncoder.encode("Test-Password-2026!");
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void savesAndReloadsUserWithCompanyHashAndTextualRole(UserRole role) {
        AppUser saved = users.saveAndFlush(new AppUser(company, " PILOT@EXAMPLE.COM ", passwordHash, role));
        Long id = saved.getId();
        entityManager.clear();

        AppUser reloaded = users.findById(id).orElseThrow();
        assertEquals("pilot@example.com", reloaded.getEmail());
        assertEquals(company.getId(), reloaded.getCompany().getId());
        assertEquals(role, reloaded.getRole());
        assertEquals(role.name(), entityManager.createNativeQuery(
                "SELECT role FROM app_users WHERE id = ?", String.class).setParameter(1, id).getSingleResult());
        assertEquals(passwordHash, reloaded.getPasswordHash());
        assertTrue(passwordEncoder.matches("Test-Password-2026!", reloaded.getPasswordHash()));
        assertTrue(reloaded.isActive());
    }

    @Test
    void duplicateEmailCannotCreateAnAccountInAnotherCompany() {
        Company second = companies.saveAndFlush(new Company("İkinci Kullanıcı Firması"));
        users.saveAndFlush(new AppUser(company, "analyst@example.com", passwordHash, UserRole.ANALYST));

        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> users.saveAndFlush(new AppUser(second, " ANALYST@EXAMPLE.COM ",
                        passwordHash, UserRole.ADMIN)));

        assertEquals("23505", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }

    @Test
    void oneCompanyCanHaveMultipleDistinctUsers() {
        AppUser first = users.saveAndFlush(new AppUser(company, "admin@example.com", passwordHash, UserRole.ADMIN));
        AppUser second = users.saveAndFlush(new AppUser(company, "analyst@example.com", passwordHash, UserRole.ANALYST));

        assertNotEquals(first.getId(), second.getId());
        assertEquals(first.getCompany().getId(), second.getCompany().getId());
    }

    @Test
    void findsEmailWithoutCaseSensitivity() {
        AppUser saved = users.saveAndFlush(new AppUser(company, "pilot@example.com", passwordHash, UserRole.ANALYST));
        entityManager.clear();

        assertEquals(saved.getId(), users.findByEmailIgnoreCase("PILOT@EXAMPLE.COM").orElseThrow().getId());
    }

    @Test
    void unknownEmailReturnsEmpty() {
        assertTrue(users.findByEmailIgnoreCase("unknown-user@example.com").isEmpty());
    }

    @Test
    void deactivationPreservesIdentityCompanyAndHash() {
        AppUser user = users.saveAndFlush(new AppUser(company, "admin@example.com", passwordHash, UserRole.ADMIN));
        user.deactivate();
        users.flush();
        entityManager.clear();

        AppUser reloaded = users.findById(user.getId()).orElseThrow();
        assertFalse(reloaded.isActive());
        assertEquals(company.getId(), reloaded.getCompany().getId());
        assertEquals(passwordHash, reloaded.getPasswordHash());
        assertEquals(UserRole.ADMIN, reloaded.getRole());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "not-an-email"})
    void rejectsMissingOrInvalidEmail(String email) {
        assertThrows(ConstraintViolationException.class,
                () -> users.saveAndFlush(new AppUser(company, email, passwordHash, UserRole.ANALYST)));
    }

    @Test
    void rejectsEmailLongerThanItsColumn() {
        assertThrows(ConstraintViolationException.class,
                () -> users.saveAndFlush(new AppUser(company, "x".repeat(256) + "@example.com",
                        passwordHash, UserRole.ANALYST)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"plain-password", "{noop}plain-password", "{bcrypt}invalid"})
    void rejectsMissingOrUnencodedPassword(String hash) {
        assertThrows(ConstraintViolationException.class,
                () -> users.saveAndFlush(new AppUser(company, "analyst@example.com", hash, UserRole.ANALYST)));
    }

    @Test
    void rejectsUserWithoutCompany() {
        assertThrows(ConstraintViolationException.class,
                () -> users.saveAndFlush(new AppUser(null, "analyst@example.com", passwordHash, UserRole.ANALYST)));
    }

    @Test
    void rejectsUserWithoutRole() {
        assertThrows(ConstraintViolationException.class,
                () -> users.saveAndFlush(new AppUser(company, "analyst@example.com", passwordHash, null)));
    }
}
