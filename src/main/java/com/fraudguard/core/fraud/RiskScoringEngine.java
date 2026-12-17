package com.fraudguard.core.fraud;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RiskScoringEngine {

    public int calculate(List<FraudRuleResult> matches) {
        long total = matches.stream().mapToLong(FraudRuleResult::score).sum();
        return (int) Math.min(100, total);
    }
}
