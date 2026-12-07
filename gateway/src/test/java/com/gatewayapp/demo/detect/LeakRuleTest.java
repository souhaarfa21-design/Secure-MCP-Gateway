package com.gatewayapp.demo.detect;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Roadmap "ready when": a 4,812-row result is flagged and a 30-row one isn't. */
class LeakRuleTest {

    // same values as application.properties: cap 1000, 5 samples, never below 40 rows
    private final LeakRule rule = new LeakRule(1000, 5, 40);

    // a typical history: answers of 1 to 30 rows, average 12, standard deviation 9
    private static final double AVG = 12, STDDEV = 9;
    private static final long SAMPLES = 25;

    @Test
    void hugeResultIsFlagged() {
        assertTrue(rule.check(4812, AVG, STDDEV, SAMPLES).suspicious());
    }

    @Test
    void thirtyRowsIsNormal() {
        assertFalse(rule.check(30, AVG, STDDEV, SAMPLES).suspicious());
    }

    @Test
    void aboveThreeSigmaIsFlagged() {
        // 12 + 3 x 9 = 39 → floor 40 → 45 is above it
        assertTrue(rule.check(45, AVG, STDDEV, SAMPLES).suspicious());
    }

    @Test
    void shortHistoryOnlyUsesTheCap() {
        assertFalse(rule.check(200, 1, 0, 2).suspicious());
        assertTrue(rule.check(1001, 1, 0, 2).suspicious());
    }

    @Test
    void steadyUserIsNotFlaggedForASmallBump() {
        // always 1 row (stddev 0): the 40-row floor stops 3 rows from looking like a leak
        assertFalse(rule.check(3, 1, 0, 50).suspicious());
    }
}
