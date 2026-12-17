package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FraudAssessmentServiceTest {

    @ParameterizedTest
    @CsvSource({
            "99999.99, 0, APPROVED, 0",
            "100000, 0, APPROVED, 0",
            "100000.01, 100, SUSPICIOUS, 1"
    })
    void assessesActualHighAmountRule(BigDecimal amount, int score,
                                     TransactionStatus status, int matchCount) {
        FraudAssessmentService service = serviceWith(List.of(new HighAmountRule()));
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(amount);

        FraudAssessment assessment = service.assess(transaction);

        assertEquals(score, assessment.riskScore());
        assertEquals(status, assessment.status());
        assertEquals(matchCount, assessment.matchedRules().size());
        if (matchCount > 0) {
            assertEquals("HIGH_AMOUNT", assessment.matchedRules().getFirst().code());
            assertEquals("İşlem tutarı 100.000 sınırını aşıyor.",
                    assessment.matchedRules().getFirst().reason());
        }
    }

    @Test
    void combinesSeveralRulesAndPreservesAllReasons() {
        FraudRuleResult first = new FraudRuleResult("FIRST", "Birinci gerekçe", 60);
        FraudRuleResult second = new FraudRuleResult("SECOND", "İkinci gerekçe", 70);
        FraudAssessmentService service = serviceWith(List.of(
                transaction -> Optional.of(first),
                transaction -> Optional.empty(),
                transaction -> Optional.of(second)));

        FraudAssessment assessment = service.assess(new FraudTransaction());

        assertEquals(100, assessment.riskScore());
        assertEquals(TransactionStatus.SUSPICIOUS, assessment.status());
        assertEquals(List.of(first, second), assessment.matchedRules());
    }

    @Test
    void assessmentKeepsAnImmutableSnapshotOfMatchedRules() {
        var matches = new ArrayList<FraudRuleResult>();
        var result = new FraudRuleResult("FIRST", "Gerekçe", 40);
        matches.add(result);
        var assessment = new FraudAssessment(40, TransactionStatus.APPROVED, "rules-v1", matches);

        matches.clear();

        assertEquals(List.of(result), assessment.matchedRules());
        assertThrows(UnsupportedOperationException.class,
                () -> assessment.matchedRules().clear());
    }

    private FraudAssessmentService serviceWith(List<FraudRule> rules) {
        return new FraudAssessmentService(
                new FraudRuleEngine(rules), new RiskScoringEngine(), new DecisionEngine());
    }
}
