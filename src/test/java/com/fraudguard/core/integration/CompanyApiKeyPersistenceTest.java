package com.fraudguard.core.integration;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.CompanyApiKey;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.security.ApiKeyGenerator;
import com.fraudguard.core.service.CompanyApiKeyService;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CompanyApiKeyPersistenceTest {

    @Autowired
    private CompanyApiKeyRepository repository;

    @Autowired
    private CompanyRepository companies;

    @Autowired
    private ApiKeyGenerator generator;

    @Autowired
    private CompanyApiKeyService service;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndReloadsDigestWithTheCorrectCompany() {
        Company company = companies.saveAndFlush(new Company("API Key Test Firması"));
        String rawKey = generator.generate();
        String hash = generator.hash(rawKey);
        CompanyApiKey saved = repository.saveAndFlush(new CompanyApiKey(company, hash));
        Long id = saved.getId();
        assertNotNull(id);
        entityManager.clear();

        CompanyApiKey reloaded = repository.findByKeyHash(hash).orElseThrow();

        assertEquals(id, reloaded.getId());
        assertEquals(company.getId(), reloaded.getCompany().getId());
        assertEquals(hash, reloaded.getKeyHash());
        assertNotEquals(rawKey, reloaded.getKeyHash());
        assertTrue(reloaded.isActive());
        assertTrue(repository.findByKeyHash(rawKey).isEmpty());
    }

    @Test
    void serviceIssuesKeyAndPersistsOnlyItsDigest() {
        Company company = companies.saveAndFlush(new Company("Service Anahtar Test Firması"));
        long countBefore = repository.count();

        String rawKey = service.issueKey(company.getId());
        entityManager.flush();
        entityManager.clear();

        String hash = generator.hash(rawKey);
        CompanyApiKey stored = repository.findByKeyHash(hash).orElseThrow();
        assertEquals(company.getId(), stored.getCompany().getId());
        assertEquals(hash, stored.getKeyHash());
        assertNotEquals(rawKey, stored.getKeyHash());
        assertTrue(stored.isActive());
        assertTrue(repository.findByKeyHash(rawKey).isEmpty());
        assertEquals(countBefore + 1, repository.count());
    }

    @Test
    void allowsMultipleDistinctKeysForOneCompany() {
        Company company = companies.saveAndFlush(new Company("Çok Anahtarlı Firma"));
        CompanyApiKey first = repository.saveAndFlush(
                new CompanyApiKey(company, generator.hash(generator.generate())));
        CompanyApiKey second = repository.saveAndFlush(
                new CompanyApiKey(company, generator.hash(generator.generate())));
        Long firstId = first.getId();
        Long secondId = second.getId();
        entityManager.clear();

        assertNotEquals(firstId, secondId);
        assertEquals(company.getId(), repository.findById(firstId).orElseThrow().getCompany().getId());
        assertEquals(company.getId(), repository.findById(secondId).orElseThrow().getCompany().getId());
    }

    @Test
    void persistsRevocationWithoutChangingDigestOrCompany() {
        Company company = companies.saveAndFlush(new Company("Anahtar İptal Test Firması"));
        String hash = generator.hash(generator.generate());
        CompanyApiKey key = repository.saveAndFlush(new CompanyApiKey(company, hash));

        key.revoke();
        repository.flush();
        entityManager.clear();

        CompanyApiKey reloaded = repository.findByKeyHash(hash).orElseThrow();
        assertFalse(reloaded.isActive());
        assertEquals(hash, reloaded.getKeyHash());
        assertEquals(company.getId(), reloaded.getCompany().getId());
    }

    @Test
    void returnsEmptyForUnknownDigest() {
        assertTrue(repository.findByKeyHash(generator.hash("unknown-test-key")).isEmpty());
    }

    @Test
    void rejectsKeyWithoutACompany() {
        String hash = generator.hash(generator.generate());

        assertThrows(ConstraintViolationException.class,
                () -> repository.saveAndFlush(new CompanyApiKey(null, hash)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"fg_not_a_hash"})
    void rejectsMissingOrMalformedDigest(String hash) {
        Company company = companies.saveAndFlush(new Company("Geçersiz Özet Test Firması"));

        assertThrows(ConstraintViolationException.class,
                () -> repository.saveAndFlush(new CompanyApiKey(company, hash)));
    }

    @Test
    void rejectsDuplicateDigestAcrossCompanies() {
        Company first = companies.saveAndFlush(new Company("Birinci Anahtar Firması"));
        Company second = companies.saveAndFlush(new Company("İkinci Anahtar Firması"));
        String hash = generator.hash(generator.generate());
        repository.saveAndFlush(new CompanyApiKey(first, hash));

        var failure = assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(new CompanyApiKey(second, hash)));

        assertEquals("23505", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
    }
}
