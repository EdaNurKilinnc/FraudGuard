package com.fraudguard.core.security;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.CompanyApiKey;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

@Service
public class ApiKeyAuthenticationService {

    static final String INVALID_KEY_MESSAGE = "API anahtarı eksik veya geçersiz.";
    private static final Pattern KEY_FORMAT = Pattern.compile("fg_[A-Za-z0-9_-]{43}");

    private final CompanyApiKeyRepository keys;
    private final ApiKeyGenerator generator;

    public ApiKeyAuthenticationService(CompanyApiKeyRepository keys, ApiKeyGenerator generator) {
        this.keys = keys;
        this.generator = generator;
    }

    @Transactional(readOnly = true)
    public CompanyPrincipal authenticate(String rawKey) {
        if (rawKey == null || !KEY_FORMAT.matcher(rawKey).matches()) {
            throw new BadCredentialsException(INVALID_KEY_MESSAGE);
        }
        CompanyApiKey key = keys.findByKeyHash(generator.hash(rawKey))
                .orElseThrow(() -> new BadCredentialsException(INVALID_KEY_MESSAGE));
        if (!key.isActive()) {
            throw new BadCredentialsException(INVALID_KEY_MESSAGE);
        }
        Company company = key.getCompany();
        if (!company.isActive()) {
            throw new BadCredentialsException(INVALID_KEY_MESSAGE);
        }
        return new CompanyPrincipal(company.getId());
    }
}
