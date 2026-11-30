package com.gatewayapp.demo.alerts;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Denial alerts (week 3 Tue, Person B): spotting someone who is probing for permissions.
 *
 * Every 30 seconds (app.alerts.check-interval) this job counts, per user, the tool calls the
 * gateway BLOCKED in the last 5 minutes. At 5 or more (app.alerts.denial-threshold), it raises
 * a DENIALS alert. One refused call is normal (the model guessed wrong); a burst is not.
 *
 * Why a scheduled job and not a check on every call? It keeps the tool calls fast, and the
 * same SQL is easy to show to the jury:
 *     ... WHERE decision = 'BLOCKED' AND created_at > now() - interval '5 minutes'
 */
@Component
public class DenialAlertJob {

    private static final Logger log = LoggerFactory.getLogger(DenialAlertJob.class);

    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final int threshold;
    private final int windowMinutes;

    public DenialAlertJob(JdbcTemplate jdbc, AlertService alerts,
                          @Value("${app.alerts.denial-threshold:5}") int threshold,
                          @Value("${app.alerts.denial-window-minutes:5}") int windowMinutes) {
        this.jdbc = jdbc;
        this.alerts = alerts;
        this.threshold = threshold;
        this.windowMinutes = windowMinutes;
    }

    @Scheduled(fixedDelayString = "${app.alerts.check-interval:30s}", initialDelayString = "10s")
    public void checkDenials() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT username, max(agent) AS agent, count(*) AS denials,
                       string_agg(DISTINCT tool, ', ') AS tools,
                       string_agg(DISTINCT coalesce(control, '?'), ', ') AS controls
                FROM audit_log
                WHERE decision = 'BLOCKED'
                  AND created_at > now() - make_interval(mins => ?)
                GROUP BY username
                HAVING count(*) >= ?
                """, windowMinutes, threshold);
        for (Map<String, Object> r : rows) {
            String user = (String) r.get("username");
            long denials = ((Number) r.get("denials")).longValue();
            String details = user + " had " + denials + " blocked calls in the last " + windowMinutes
                    + " minutes (tools: " + r.get("tools") + "; controls: " + r.get("controls") + ")";
            // dedupe on the user only (details change as the count grows): one alert per window
            Integer open = jdbc.queryForObject("""
                    SELECT count(*) FROM alerts WHERE type = 'DENIALS' AND username = ?
                      AND created_at > now() - make_interval(mins => ?)
                    """, Integer.class, user, windowMinutes);
            if (open != null && open == 0) {
                alerts.raise(AlertService.DENIALS, denials >= threshold * 2L ? "HIGH" : "MEDIUM",
                        user, (String) r.get("agent"), null, details, windowMinutes);
            }
        }
        if (!rows.isEmpty()) {
            log.debug("Denial check: {} user(s) over the threshold", rows.size());
        }
    }
}
