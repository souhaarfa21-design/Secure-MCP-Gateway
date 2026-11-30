package com.gatewayapp.demo.detect;

/**
 * The leak rule on its own, with no database, so it is easy to unit-test.
 *
 * A result is suspicious when it is much bigger than what this user usually gets from
 * this tool:
 *
 *     rows > average + 3 × standard deviation       (the "3-sigma" rule)
 *
 * or bigger than a fixed cap, whatever the history says.
 *
 * Two safety nets for a short history:
 *  - fewer than minSamples earlier calls → only the cap applies (not enough data to judge)
 *  - the threshold never goes under minRows, so a user who always got 1 row is not
 *    flagged the first time they get 3.
 */
public record LeakRule(long cap, int minSamples, long minRows) {

    public record Verdict(boolean suspicious, double threshold, String reason) {}

    public Verdict check(long rows, double avg, double stddev, long samples) {
        if (rows > cap) {
            return new Verdict(true, cap, rows + " rows is above the fixed cap of " + cap);
        }
        if (samples < minSamples) {
            return new Verdict(false, cap, "not enough history (" + samples + " earlier calls)");
        }
        double threshold = Math.max(minRows, avg + 3 * stddev);
        if (rows > threshold) {
            return new Verdict(true, threshold, String.format(
                    "%d rows is above average + 3 x stddev (%.1f + 3 x %.1f = %.1f)", rows, avg, stddev, threshold));
        }
        return new Verdict(false, threshold, "normal size");
    }
}
