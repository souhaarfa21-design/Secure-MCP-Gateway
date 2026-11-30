package com.gatewayapp.demo.detect;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.gatewayapp.demo.alerts.AlertService;
import com.gatewayapp.demo.audit.AuditNotes;
import com.gatewayapp.demo.audit.Control;

/**
 * Leak detector (week 3 Mon, Person A): "is this result suspiciously large?"
 *
 * Called by the AuditAspect after each data tool returned, BEFORE its own audit row is
 * written, so the history does not include the call being judged.
 *
 * Two checks:
 *  1. one call:   rows vs this user's history for this tool (LeakRule: 3-sigma + cap).
 *                 The statistics come straight from SQL: avg() and stddev_samp().
 *  2. a window:   total rows this user read in the last 10 minutes. The SQL guard caps each
 *                 query at 50 rows, so a patient attacker would page through the table
 *                 (OFFSET 0, 50, 100 …). Each page looks normal; the sum does not.
 *
 * It only FLAGS (audit decision FLAGGED + an alert). The rows were already limited by the
 * SQL guard and filtered by row-level security; the alert is for a human to investigate.
 */
@Component
public class LeakDetector {

    private static final Logger log = LoggerFactory.getLogger(LeakDetector.class);

    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final LeakRule rule;
    private final long windowCap;
    private final int windowMinutes;

    public LeakDetector(JdbcTemplate jdbc, AlertService alerts,
                        @Value("${app.leak.cap:1000}") long cap,
                        @Value("${app.leak.min-samples:5}") int minSamples,
                        @Value("${app.leak.min-rows:40}") long minRows,
                        @Value("${app.leak.window-cap:300}") long windowCap,
                        @Value("${app.leak.window-minutes:10}") int windowMinutes) {
        this.jdbc = jdbc;
        this.alerts = alerts;
        this.rule = new LeakRule(cap, minSamples, minRows);
        this.windowCap = windowCap;
        this.windowMinutes = windowMinutes;
    }

    public void check(String username, String agent, String tool, int rows) {
        Map<String, Object> stats = jdbc.queryForMap("""
                SELECT coalesce(avg(row_count), 0)         AS avg,
                       coalesce(stddev_samp(row_count), 0) AS stddev,
                       count(*)                            AS samples
                FROM audit_log
                WHERE username = ? AND tool = ? AND row_count IS NOT NULL
                  AND decision IN ('ALLOWED', 'FLAGGED')
                  AND created_at > now() - interval '30 days'
                """, username, tool);
        LeakRule.Verdict one = rule.check(rows,
                ((Number) stats.get("avg")).doubleValue(),
                ((Number) stats.get("stddev")).doubleValue(),
                ((Number) stats.get("samples")).longValue());
        if (one.suspicious()) {
            AuditNotes.flag(Control.LEAK_DETECTOR, "large result: " + one.reason());
            alerts.raise(AlertService.LEAK, rows > rule.cap() ? "HIGH" : "MEDIUM", username, agent, tool,
                    username + " got " + rows + " rows from " + tool + ": " + one.reason(), 5);
        }

        Long recent = jdbc.queryForObject("""
                SELECT coalesce(sum(row_count), 0) FROM audit_log
                WHERE username = ? AND tool = ? AND created_at > now() - make_interval(mins => ?)
                """, Long.class, username, tool, windowMinutes);
        long total = (recent == null ? 0 : recent) + rows;
        if (total > windowCap) {
            AuditNotes.flag(Control.LEAK_DETECTOR, "bulk read: " + total + " rows in " + windowMinutes + " min");
            alerts.raise(AlertService.LEAK, "HIGH", username, agent, tool,
                    username + " read " + total + " rows from " + tool + " in " + windowMinutes
                            + " minutes (cap " + windowCap + "): possible bulk export page by page", windowMinutes);
        }
        log.debug("Leak check {} {} rows={} → {}", username, tool, rows, one.reason());
    }
}
