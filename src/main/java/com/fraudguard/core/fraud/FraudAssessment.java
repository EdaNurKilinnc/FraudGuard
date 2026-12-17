package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.TransactionStatus;

import java.util.List;

public record FraudAssessment(
        int riskScore,
        TransactionStatus status,
        String assessmentVersion,
        List<FraudRuleResult> matchedRules
) {
    public FraudAssessment {
        matchedRules = List.copyOf(matchedRules);
    }
}
