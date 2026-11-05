package com.fraudguard.core.service;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import com.fraudguard.core.repository.FraudTransactionRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FraudDetectionServiceTest {

    @ParameterizedTest
    @CsvSource({
            "99999.99, APPROVED",
            "100000, APPROVED",
            "100000.01, SUSPICIOUS"
    })
    void classifiesAndSavesTransaction(BigDecimal amount, TransactionStatus expectedStatus) {
        FraudTransactionRepository repository = mock(FraudTransactionRepository.class);
        FraudDetectionService service = new FraudDetectionService(repository);
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(amount);

        when(repository.save(same(transaction))).thenAnswer(invocation -> {
            assertEquals(expectedStatus, transaction.getStatus());
            assertNotNull(transaction.getTransactionDate());
            return transaction;
        });

        LocalDateTime before = LocalDateTime.now();
        FraudTransaction result = service.processTransaction(transaction);
        LocalDateTime after = LocalDateTime.now();

        assertSame(transaction, result);
        assertFalse(transaction.getTransactionDate().isBefore(before));
        assertFalse(transaction.getTransactionDate().isAfter(after));
        verify(repository).save(same(transaction));
    }
}
