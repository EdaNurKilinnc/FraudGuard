package com.fraudguard.core.fraud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RiskScoringEngineTest {

    private final RiskScoringEngine engine = new RiskScoringEngine();

    @Test
    void noMatchesProducesZeroScore() {
        assertEquals(0, engine.calculate(List.of()));
    }

    @ParameterizedTest
    @CsvSource({"20, 30, 50", "40, 60, 100", "80, 70, 100"})
    void addsScoresAndCapsTotalAt100(int first, int second, int expected) {
        var matches = List.of(
                new FraudRuleResult("FIRST", "Birinci gerekçe", first),
                new FraudRuleResult("SECOND", "İkinci gerekçe", second));

        assertEquals(expected, engine.calculate(matches));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void rejectsRuleScoresOutsideSupportedRange(int score) {
        assertThrows(IllegalArgumentException.class,
                () -> new FraudRuleResult("INVALID", "Geçersiz puan", score));
    }
}
