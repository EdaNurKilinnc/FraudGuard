package com.fraudguard.core.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiKeyGeneratorTest {

    private final ApiKeyGenerator generator = new ApiKeyGenerator();

    @Test
    void generatesUrlSafeKeyContaining256RandomBits() {
        String key = generator.generate();

        assertTrue(key.matches("fg_[A-Za-z0-9_-]{43}"));
        assertEquals(32, Base64.getUrlDecoder().decode(key.substring(3)).length);
    }

    @Test
    void doesNotReuseKeysAcrossCalls() {
        Set<String> keys = new HashSet<>();
        for (int index = 0; index < 100; index++) {
            keys.add(generator.generate());
        }

        assertEquals(100, keys.size());
    }

    @Test
    void hashMatchesKnownSha256Vector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                generator.hash("abc"));
    }

    @Test
    void sameKeyProducesSameHash() {
        String key = generator.generate();

        assertEquals(generator.hash(key), generator.hash(key));
    }

    @Test
    void hashesTheFullKeyIncludingItsPrefix() {
        assertNotEquals(generator.hash("test-key"), generator.hash("fg_test-key"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void rejectsMissingOrBlankKey(String key) {
        assertThrows(IllegalArgumentException.class, () -> generator.hash(key));
    }
}
