package com.fraudguard.core.fraud;

public record FraudRuleResult(String code, String reason, int score) {

    public FraudRuleResult {
        if (score < 0 || score > 100) {
            throw new IllegalArgumentException("Kural puanı 0 ile 100 arasında olmalıdır.");
        }
    }
}
