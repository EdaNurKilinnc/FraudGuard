package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HighAmountRuleTest {

    private final HighAmountRule rule = new HighAmountRule();

    @ParameterizedTest
    @CsvSource({
            "99999.99, false",
            "100000, false",
            "100000.01, true"
    })
    void matchesOnlyAmountsAboveLimit(BigDecimal amount, boolean expectedMatch) {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(amount);

        var result = rule.evaluate(transaction);

        assertEquals(expectedMatch, result.isPresent());
        if (expectedMatch) {
            assertEquals("HIGH_AMOUNT", result.orElseThrow().code());
            assertEquals(100, result.orElseThrow().score());
            assertEquals("İşlem tutarı 100.000 sınırını aşıyor.", result.orElseThrow().reason());
        }
    }

    @Test
    void evaluationDoesNotMutateTransaction() {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setId(42L);
        transaction.setAmount(new BigDecimal("100000.01"));
        transaction.setMerchantId("merchant-1");
        transaction.setCustomerId("customer-1");
        LocalDateTime date = LocalDateTime.of(2026, 12, 3, 12, 0);
        transaction.setTransactionDate(date);
        transaction.setStatus(TransactionStatus.PENDING);

        rule.evaluate(transaction);

        assertEquals(42L, transaction.getId());
        assertEquals(new BigDecimal("100000.01"), transaction.getAmount());
        assertEquals("merchant-1", transaction.getMerchantId());
        assertEquals("customer-1", transaction.getCustomerId());
        assertEquals(date, transaction.getTransactionDate());
        assertEquals(TransactionStatus.PENDING, transaction.getStatus());
    }
}
