package com.fraudguard.core.security;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.CompanyApiKey;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ApiKeyAuthenticationServiceTest {

    private final CompanyApiKeyRepository keys = mock(CompanyApiKeyRepository.class);
    private final ApiKeyGenerator generator = mock(ApiKeyGenerator.class);
    private final ApiKeyAuthenticationService service = new ApiKeyAuthenticationService(keys, generator);
    private final String rawKey = new ApiKeyGenerator().generate();
    private final String hash = "a".repeat(64);

    @Test
    void authenticatesActiveKeyAndCompanyUsingTheDigest() {
        var company = mock(Company.class);
        when(company.getId()).thenReturn(42L);
        when(company.isActive()).thenReturn(true);
        activeKey(company);

        assertEquals(new CompanyPrincipal(42L), service.authenticate(rawKey));

        verify(generator).hash(rawKey);
        verify(keys).findByKeyHash(hash);
        verifyNoMoreInteractions(generator, keys);
    }

    @ParameterizedTest
    @MethodSource("malformedKeys")
    void rejectsMalformedKeysBeforeHashingOrDatabaseAccess(String key) {
        assertThrows(BadCredentialsException.class, () -> service.authenticate(key));

        verifyNoInteractions(generator, keys);
    }

    @Test
    void rejectsUnknownKeyWithGenericMessage() {
        when(generator.hash(rawKey)).thenReturn(hash);
        when(keys.findByKeyHash(hash)).thenReturn(Optional.empty());

        var failure = assertThrows(BadCredentialsException.class, () -> service.authenticate(rawKey));

        assertEquals(ApiKeyAuthenticationService.INVALID_KEY_MESSAGE, failure.getMessage());
    }

    @Test
    void rejectsRevokedKeyBeforeCheckingCompany() {
        var company = mock(Company.class);
        var key = activeKey(company);
        when(key.isActive()).thenReturn(false);

        assertThrows(BadCredentialsException.class, () -> service.authenticate(rawKey));
        verifyNoInteractions(company);
    }

    @Test
    void rejectsInactiveCompany() {
        var company = mock(Company.class);
        when(company.isActive()).thenReturn(false);
        activeKey(company);

        assertThrows(BadCredentialsException.class, () -> service.authenticate(rawKey));
    }

    @Test
    void propagatesDatabaseFailureInsteadOfCallingItInvalidCredentials() {
        when(generator.hash(rawKey)).thenReturn(hash);
        var failure = new DataAccessResourceFailureException("Test database unavailable");
        when(keys.findByKeyHash(hash)).thenThrow(failure);

        assertSame(failure, assertThrows(DataAccessResourceFailureException.class,
                () -> service.authenticate(rawKey)));
    }

    private CompanyApiKey activeKey(Company company) {
        var key = mock(CompanyApiKey.class);
        when(key.isActive()).thenReturn(true);
        when(key.getCompany()).thenReturn(company);
        when(generator.hash(rawKey)).thenReturn(hash);
        when(keys.findByKeyHash(hash)).thenReturn(Optional.of(key));
        return key;
    }

    private static Stream<String> malformedKeys() {
        return Stream.of(null, "", " ", "invalid", "fg_" + "a".repeat(42),
                "fg_" + "a".repeat(44), "fg_" + "a".repeat(42) + "!", "fg_" + "a".repeat(43) + " ");
    }
}
