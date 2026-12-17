package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;

import java.util.Optional;

public interface FraudRule {

    Optional<FraudRuleResult> evaluate(FraudTransaction transaction);
}
