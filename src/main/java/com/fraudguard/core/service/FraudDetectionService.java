package com.fraudguard.core.service;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import com.fraudguard.core.exception.TransactionNotFoundException;
import com.fraudguard.core.repository.FraudTransactionRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class FraudDetectionService {

    private final FraudTransactionRepository repository;

    public FraudDetectionService(FraudTransactionRepository repository) {
        this.repository = repository;
    }

    // Mevcut fraud analizimiz
    public FraudTransaction processTransaction(FraudTransaction transaction) {

        transaction.setTransactionDate(LocalDateTime.now());

        BigDecimal limit = new BigDecimal("100000");

        if (transaction.getAmount().compareTo(limit) > 0) {
            transaction.setStatus(TransactionStatus.SUSPICIOUS);
        } else {
            transaction.setStatus(TransactionStatus.APPROVED);
        }

        return repository.save(transaction);
    }

    // Yeni: ID ile işlem sorgulama
    public FraudTransaction getTransactionById(Long id) {

        return repository.findById(id)
                .orElseThrow(() -> new TransactionNotFoundException(id));
    }

    // Yeni: İşlemleri sayfalayarak listeleme
    public Page<FraudTransaction> getTransactions(Pageable pageable) {
        return repository.findAll(pageable);
    }
}