package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FraudAssessmentService {

    private static final String ASSESSMENT_VERSION = "rules-v1";

    private final FraudRuleEngine ruleEngine;
    private final RiskScoringEngine scoringEngine;
    private final DecisionEngine decisionEngine;

    public FraudAssessmentService(FraudRuleEngine ruleEngine, RiskScoringEngine scoringEngine,
                                  DecisionEngine decisionEngine) {
        this.ruleEngine = ruleEngine;
        this.scoringEngine = scoringEngine;
        this.decisionEngine = decisionEngine;
    }

    public FraudAssessment assess(FraudTransaction transaction) {
        List<FraudRuleResult> matches = ruleEngine.evaluate(transaction);
        int riskScore = scoringEngine.calculate(matches);
        return new FraudAssessment(
                riskScore, decisionEngine.decide(riskScore), ASSESSMENT_VERSION, matches);
    }
}
