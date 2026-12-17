package com.fraudguard.core.fraud;

import com.fraudguard.core.entity.TransactionStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DecisionEngineTest {

    private final DecisionEngine engine = new DecisionEngine();

    @ParameterizedTest
    @CsvSource({
            "0, APPROVED",
            "1, APPROVED",
            "99, APPROVED",
            "100, SUSPICIOUS"
    })
    void decidesAtRiskThreshold(int score, TransactionStatus expected) {
        assertEquals(expected, engine.decide(score));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void rejectsScoresOutsideSupportedRange(int score) {
        assertThrows(IllegalArgumentException.class, () -> engine.decide(score));
    }
}
