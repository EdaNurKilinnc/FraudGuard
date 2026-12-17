package com.fraudguard.core.integration;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.repository.CompanyRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CompanyPersistenceTest {

    @Autowired
    private CompanyRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndReloadsTwoDistinctCompanies() {
        Company demo = repository.saveAndFlush(new Company("FraudGuard Demo"));
        Company second = repository.saveAndFlush(new Company("İkinci Test Firması"));
        Long demoId = demo.getId();
        Long secondId = second.getId();
        assertNotNull(demoId);
        assertNotNull(secondId);
        assertNotEquals(demoId, secondId);

        entityManager.clear();

        Company reloadedDemo = repository.findById(demoId).orElseThrow();
        Company reloadedSecond = repository.findById(secondId).orElseThrow();
        assertEquals("FraudGuard Demo", reloadedDemo.getName());
        assertEquals("İkinci Test Firması", reloadedSecond.getName());
        assertTrue(reloadedDemo.isActive());
        assertTrue(reloadedSecond.isActive());
    }

    @Test
    void companyNamesDoNotActAsUniqueIdentity() {
        Company first = repository.saveAndFlush(new Company("Aynı Firma Adı"));
        Company second = repository.saveAndFlush(new Company("Aynı Firma Adı"));

        assertNotEquals(first.getId(), second.getId());
    }

    @Test
    void acceptsNameAt255CharacterLimit() {
        Company company = repository.saveAndFlush(new Company("x".repeat(255)));
        entityManager.clear();

        assertEquals(255, repository.findById(company.getId()).orElseThrow().getName().length());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "	"})
    void rejectsMissingOrBlankCompanyName(String name) {
        assertThrows(ConstraintViolationException.class,
                () -> repository.saveAndFlush(new Company(name)));
    }

    @Test
    void rejectsNameLongerThanDatabaseColumn() {
        assertThrows(ConstraintViolationException.class,
                () -> repository.saveAndFlush(new Company("x".repeat(256))));
    }
}
