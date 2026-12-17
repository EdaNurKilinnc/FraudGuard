package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.TransactionStatus;
import org.springframework.stereotype.Component;

@Component
public class DecisionEngine {

    private static final int SUSPICIOUS_THRESHOLD = 100;

    public TransactionStatus decide(int riskScore) {
        if (riskScore < 0 || riskScore > 100) {
            throw new IllegalArgumentException("Risk puanı 0 ile 100 arasında olmalıdır.");
        }
        if (riskScore >= SUSPICIOUS_THRESHOLD) {
            return TransactionStatus.SUSPICIOUS;
        }
        return TransactionStatus.APPROVED;
    }
}
