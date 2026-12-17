package com.fraudguard.core.idempotency;

import com.fraudguard.core.dto.FraudTransactionResponse;
import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.service.FraudDetectionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class IdempotentTransactionService {
    private final FraudDetectionService fraud;
    private final IdempotencyRepository records;
    private final TransactionRequestFingerprint fingerprint;
    private final ObjectMapper mapper;

    public IdempotentTransactionService(FraudDetectionService fraud, IdempotencyRepository records,
            TransactionRequestFingerprint fingerprint, ObjectMapper mapper) {
        this.fraud = fraud; this.records = records; this.fingerprint = fingerprint; this.mapper = mapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 30)
    public FraudTransactionResponse process(FraudTransaction transaction, Long companyId, String key) {
        if (key == null) return create(transaction, companyId);
        if (!key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key 1-128 karakter olmalı; yalnızca harf, rakam ve ._:- içerebilir.");
        String hash = fingerprint.calculate(companyId, transaction);
        if (!records.claim(companyId, key, hash)) {
            var stored = records.find(companyId, key).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.CONFLICT, "İstek kaydı henüz hazır değil; yeniden deneyin."));
            if (!hash.equals(stored.requestHash()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Aynı Idempotency-Key farklı işlem bilgileriyle kullanılamaz.");
            if (!"COMPLETED".equals(stored.status()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "İstek halen işleniyor; yeniden deneyin.");
            return mapper.readValue(stored.responseBody(), FraudTransactionResponse.class);
        }
        FraudTransactionResponse response = create(transaction, companyId);
        records.complete(companyId, key, hash, response.id(), mapper.writeValueAsString(response));
        return response;
    }

    private FraudTransactionResponse create(FraudTransaction transaction, Long companyId) {
        return FraudTransactionResponse.fromEntity(fraud.processTransaction(transaction, companyId));
    }
}
