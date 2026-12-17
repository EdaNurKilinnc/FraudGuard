package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class FraudRuleEngine {

    private final List<FraudRule> rules;

    public FraudRuleEngine(List<FraudRule> rules) {
        if (rules.isEmpty()) {
            throw new IllegalArgumentException("Fraud motoru en az bir kural içermelidir.");
        }
        this.rules = List.copyOf(rules);
    }

    public List<FraudRuleResult> evaluate(FraudTransaction transaction) {
        return rules.stream()
                .map(rule -> rule.evaluate(transaction))
                .flatMap(Optional::stream)
                .toList();
    }
}
