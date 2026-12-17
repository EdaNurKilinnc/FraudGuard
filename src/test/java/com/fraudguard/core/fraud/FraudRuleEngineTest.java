package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.FraudTransaction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FraudRuleEngineTest {

    @Test
    void runsEveryRuleAndCollectsOnlyMatches() {
        FraudTransaction transaction = new FraudTransaction();
        FraudRule first = mock(FraudRule.class);
        FraudRule second = mock(FraudRule.class);
        FraudRule third = mock(FraudRule.class);
        FraudRuleResult firstResult = new FraudRuleResult("FIRST", "Birinci gerekçe", 40);
        FraudRuleResult thirdResult = new FraudRuleResult("THIRD", "Üçüncü gerekçe", 60);
        when(first.evaluate(transaction)).thenReturn(Optional.of(firstResult));
        when(second.evaluate(transaction)).thenReturn(Optional.empty());
        when(third.evaluate(transaction)).thenReturn(Optional.of(thirdResult));
        FraudRuleEngine engine = new FraudRuleEngine(List.of(first, second, third));

        assertEquals(List.of(firstResult, thirdResult), engine.evaluate(transaction));

        verify(first).evaluate(transaction);
        verify(second).evaluate(transaction);
        verify(third).evaluate(transaction);
    }

    @Test
    void returnsEmptyResultsWhenNoRulesMatch() {
        FraudRule rule = transaction -> Optional.empty();
        FraudRuleEngine engine = new FraudRuleEngine(List.of(rule));

        assertTrue(engine.evaluate(new FraudTransaction()).isEmpty());
    }

    @Test
    void rejectsMissingRulesInsteadOfApprovingWithoutEvaluation() {
        assertThrows(IllegalArgumentException.class, () -> new FraudRuleEngine(List.of()));
    }
}
