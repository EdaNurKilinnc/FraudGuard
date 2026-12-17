package com.fraudguard.core.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class PasswordEncoderIntegrationTest {

    private static final String TEST_PASSWORD = "Demo-Password-2026!";

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void configuredEncoderStoresBcryptHashAndVerifiesTheCorrectPassword() {
        String hash = passwordEncoder.encode(TEST_PASSWORD);

        assertNotEquals(TEST_PASSWORD, hash);
        assertTrue(hash.startsWith("{bcrypt}"));
        assertTrue(passwordEncoder.matches(TEST_PASSWORD, hash));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Wrong-Password-2026!", "demo-password-2026!"})
    void incorrectPasswordDoesNotMatch(String incorrectPassword) {
        String hash = passwordEncoder.encode(TEST_PASSWORD);

        assertFalse(passwordEncoder.matches(incorrectPassword, hash));
    }

    @Test
    void randomSaltProducesDifferentHashesForTheSamePassword() {
        String firstHash = passwordEncoder.encode(TEST_PASSWORD);
        String secondHash = passwordEncoder.encode(TEST_PASSWORD);

        assertNotEquals(firstHash, secondHash);
        assertTrue(passwordEncoder.matches(TEST_PASSWORD, firstHash));
        assertTrue(passwordEncoder.matches(TEST_PASSWORD, secondHash));
    }

    @Test
    void passwordWithTurkishCharactersCanBeVerified() {
        String password = "Güçlü-Şifre-İı-2026!";
        String hash = passwordEncoder.encode(password);

        assertTrue(passwordEncoder.matches(password, hash));
        assertFalse(passwordEncoder.matches("Guclu-Sifre-Ii-2026!", hash));
    }

    @ParameterizedTest
    @ValueSource(strings = {TEST_PASSWORD, "{unknown}invalid-hash"})
    void unrecognizedStoredFormatsAreRejected(String storedValue) {
        assertThrows(IllegalArgumentException.class,
                () -> passwordEncoder.matches(TEST_PASSWORD, storedValue));
    }
}
