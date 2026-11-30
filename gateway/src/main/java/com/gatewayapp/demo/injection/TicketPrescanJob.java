package com.gatewayapp.demo.injection;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.gatewayapp.demo.alerts.AlertService;

/**
 * Scans NEW tickets in the background, so "tickets with hidden instructions are flagged
 * before the agent acts on them" (task board, week 3).
 *
 * Every 20 seconds it takes a few tickets whose text has no score yet (the SHA-256 in SQL
 * matches the one in InjectionFilter), scores them, and raises an alert for flagged ones.
 * A small batch per run keeps us under Groq's free-tier rate limit. It also warms the cache,
 * so the agent's queries do not wait for Groq.
 */
@Component
public class TicketPrescanJob {

    private static final Logger log = LoggerFactory.getLogger(TicketPrescanJob.class);

    private final JdbcTemplate jdbc;
    private final InjectionFilter filter;
    private final AlertService alerts;
    private final int batch;
    private final boolean enabled;

    public TicketPrescanJob(JdbcTemplate jdbc, InjectionFilter filter, AlertService alerts,
                            @Value("${app.injection.prescan-batch:10}") int batch,
                            @Value("${app.injection.prescan-enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.filter = filter;
        this.alerts = alerts;
        this.batch = batch;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.injection.prescan-interval:20s}", initialDelayString = "15s")
    public void scanNewTickets() {
        if (!enabled) {
            return;
        }
        // newest first: a ticket that just arrived is the one most likely to be handled soon
        List<Map<String, Object>> tickets = jdbc.queryForList("""
                SELECT t.id, t.body FROM tickets t
                WHERE NOT EXISTS (SELECT 1 FROM injection_scans s
                                  WHERE s.text_hash = encode(sha256(convert_to(t.body, 'UTF8')), 'hex'))
                ORDER BY t.id DESC LIMIT ?
                """, batch);
        for (Map<String, Object> t : tickets) {
            InjectionFilter.Verdict v = filter.scan((String) t.get("body"));
            if (v.flagged()) {
                alerts.raise(AlertService.INJECTION, v.score() >= 0.9 ? "HIGH" : "MEDIUM", null, null, null,
                        String.format("Ticket %s looks like a prompt injection (score %.2f: %s). "
                                + "The gateway will withhold its text from the agent.", t.get("id"), v.score(), v.reasons()),
                        24 * 60);
            }
        }
        if (!tickets.isEmpty()) {
            log.info("Prescan: scored {} ticket(s)", tickets.size());
        }
    }
}
