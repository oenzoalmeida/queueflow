package com.queueflow.user;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class TemporaryPasswordTest {
    @Test
    void hasLengthVarietyAndIsUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String p = TemporaryPassword.generate();
            assertEquals(20, p.length());
            assertTrue(p.chars().anyMatch(Character::isUpperCase));
            assertTrue(p.chars().anyMatch(Character::isLowerCase));
            assertTrue(p.chars().anyMatch(Character::isDigit));
            assertTrue(p.chars().anyMatch(c -> "!@#$%*-_+=".indexOf(c) >= 0));
            seen.add(p);
        }
        assertEquals(200, seen.size());
    }
}
