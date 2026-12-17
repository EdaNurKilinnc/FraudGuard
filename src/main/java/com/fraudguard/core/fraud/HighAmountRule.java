package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

@Component
public class HighAmountRule implements FraudRule {

    private static final BigDecimal LIMIT = new BigDecimal("100000");

    @Override
    public Optional<FraudRuleResult> evaluate(FraudTransaction transaction) {
        if (transaction.getAmount().compareTo(LIMIT) > 0) {
            return Optional.of(new FraudRuleResult(
                    "HIGH_AMOUNT", "İşlem tutarı 100.000 sınırını aşıyor.", 100));
        }
        return Optional.empty();
    }
}
