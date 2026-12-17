package com.fraudguard.core.idempotency;

import com.fraudguard.core.entity.FraudTransaction;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class TransactionRequestFingerprintTest {
    private final TransactionRequestFingerprint fingerprint = new TransactionRequestFingerprint();
    private FraudTransaction transaction(String merchant, String customer, String amount) {
        var value = new FraudTransaction(); value.setMerchantId(merchant); value.setCustomerId(customer);
        value.setAmount(new BigDecimal(amount)); return value;
    }
    @Test void amountScaleDoesNotChangeIdentity() {
        assertEquals(fingerprint.calculate(1L, transaction("m", "c", "100")),
                fingerprint.calculate(1L, transaction("m", "c", "100.00")));
    }
    @Test void companyIsPartOfIdentity() {
        var value = transaction("m", "c", "100");
        assertNotEquals(fingerprint.calculate(1L, value), fingerprint.calculate(2L, value));
    }
    @Test void fieldBoundariesCannotBeConfused() {
        assertNotEquals(fingerprint.calculate(1L, transaction("a:b", "c", "100")),
                fingerprint.calculate(1L, transaction("a", "b:c", "100")));
    }
    @Test void differentAmountsAreDifferentRequests() {
        assertNotEquals(fingerprint.calculate(1L, transaction("m", "c", "100")),
                fingerprint.calculate(1L, transaction("m", "c", "100.01")));
    }
    @Test void unicodeIsStableAndProducesAValidSha256Digest() {
        var value = transaction("İşyeri", "müşteri", "100");
        String first = fingerprint.calculate(1L, value);
        assertTrue(first.matches("[0-9a-f]{64}"));
        assertEquals(first, fingerprint.calculate(1L, value));
    }
    @Test void serverAssignedFieldsDoNotChangeRequestIdentity() {
        var value = transaction("m", "c", "100");
        String first = fingerprint.calculate(1L, value);
        value.setId(42L); value.setTransactionDate(java.time.LocalDateTime.now()); value.setRiskScore(100);
        assertEquals(first, fingerprint.calculate(1L, value));
    }
}
