package com.fraudguard.core.service;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.entity.CompanyApiKey;
import com.fraudguard.core.exception.CompanyNotFoundException;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.security.ApiKeyGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompanyApiKeyService {

    private final CompanyRepository companies;
    private final CompanyApiKeyRepository keys;
    private final ApiKeyGenerator generator;

    public CompanyApiKeyService(CompanyRepository companies, CompanyApiKeyRepository keys,
                                ApiKeyGenerator generator) {
        this.companies = companies;
        this.keys = keys;
        this.generator = generator;
    }

    // Açık anahtar yalnızca bu çağrının sonucunda döner; veritabanına özeti yazılır.
    @Transactional
    public String issueKey(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new IllegalArgumentException("Firma ID sıfırdan büyük olmalıdır.");
        }
        Company company = companies.findById(companyId)
                .orElseThrow(() -> new CompanyNotFoundException(companyId));
        if (!company.isActive()) {
            throw new IllegalStateException("Pasif firmaya API anahtarı oluşturulamaz. ID: " + companyId);
        }

        String rawKey = generator.generate();
        String hash = generator.hash(rawKey);
        keys.save(new CompanyApiKey(company, hash));
        return rawKey;
    }
}
