package com.fraudguard.core.service;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.CompanyApiKey;
import com.fraudguard.core.exception.CompanyNotFoundException;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.security.ApiKeyGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CompanyApiKeyServiceTest {

    private static final String RAW_KEY = "fg_test-key";
    private static final String HASH = "a".repeat(64);

    private final CompanyRepository companies = mock(CompanyRepository.class);
    private final CompanyApiKeyRepository keys = mock(CompanyApiKeyRepository.class);
    private final ApiKeyGenerator generator = mock(ApiKeyGenerator.class);
    private final CompanyApiKeyService service = new CompanyApiKeyService(companies, keys, generator);

    @Test
    void returnsRawKeyButSavesOnlyDigestForTheSelectedActiveCompany() {
        Company company = activeCompany();
        when(generator.generate()).thenReturn(RAW_KEY);
        when(generator.hash(RAW_KEY)).thenReturn(HASH);

        String result = service.issueKey(1L);

        assertEquals(RAW_KEY, result);
        var saved = ArgumentCaptor.forClass(CompanyApiKey.class);
        var order = inOrder(companies, generator, keys);
        order.verify(companies).findById(1L);
        order.verify(generator).generate();
        order.verify(generator).hash(RAW_KEY);
        order.verify(keys).save(saved.capture());
        order.verifyNoMoreInteractions();
        assertSame(company, saved.getValue().getCompany());
        assertEquals(HASH, saved.getValue().getKeyHash());
        assertNotEquals(RAW_KEY, saved.getValue().getKeyHash());
        assertTrue(saved.getValue().isActive());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void rejectsInvalidCompanyIdBeforeAccessingDependencies(Long companyId) {
        assertThrows(IllegalArgumentException.class, () -> service.issueKey(companyId));

        verifyNoInteractions(companies, keys, generator);
    }

    @Test
    void missingCompanyStopsKeyGenerationAndSaving() {
        when(companies.findById(999L)).thenReturn(Optional.empty());

        var failure = assertThrows(CompanyNotFoundException.class, () -> service.issueKey(999L));

        assertEquals("Firma bulunamadı. ID: 999", failure.getMessage());
        verifyNoInteractions(keys, generator);
    }

    @Test
    void inactiveCompanyStopsKeyGenerationAndSaving() {
        Company company = mock(Company.class);
        when(company.isActive()).thenReturn(false);
        when(companies.findById(1L)).thenReturn(Optional.of(company));

        var failure = assertThrows(IllegalStateException.class, () -> service.issueKey(1L));

        assertEquals("Pasif firmaya API anahtarı oluşturulamaz. ID: 1", failure.getMessage());
        verifyNoInteractions(keys, generator);
    }

    @Test
    void generationFailureDoesNotSaveAnyKey() {
        activeCompany();
        var failure = new IllegalStateException("Test anahtarı üretilemedi");
        when(generator.generate()).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> service.issueKey(1L)));
        verifyNoInteractions(keys);
    }

    @Test
    void hashingFailureDoesNotSaveAnyKey() {
        activeCompany();
        when(generator.generate()).thenReturn(RAW_KEY);
        var failure = new IllegalStateException("Test özeti hesaplanamadı");
        when(generator.hash(RAW_KEY)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> service.issueKey(1L)));
        verifyNoInteractions(keys);
    }

    @Test
    void saveFailureIsPropagatedInsteadOfReturningAKey() {
        activeCompany();
        when(generator.generate()).thenReturn(RAW_KEY);
        when(generator.hash(RAW_KEY)).thenReturn(HASH);
        var failure = new DataIntegrityViolationException("Test kaydı başarısız");
        when(keys.save(any(CompanyApiKey.class))).thenThrow(failure);

        assertSame(failure, assertThrows(DataIntegrityViolationException.class, () -> service.issueKey(1L)));
    }

    private Company activeCompany() {
        Company company = mock(Company.class);
        when(company.isActive()).thenReturn(true);
        when(companies.findById(1L)).thenReturn(Optional.of(company));
        return company;
    }
}
