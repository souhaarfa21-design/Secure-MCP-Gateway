package com.gatewayapp.demo.alerts;

import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stores alerts for a human to look at (React "Alerts" page).
 *
 * raise(...) does not add the same alert twice in a short time: if an alert with the same
 * type, user and tool already exists in the last few minutes, nothing new is written
 * (for INJECTION alerts the text must match too: two different tickets = two alerts).
 * Otherwise one attacker hammering the gateway would fill the page with copies.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    public static final String DENIALS = "DENIALS";
    public static final String LEAK = "LEAK";
    public static final String INJECTION = "INJECTION";

    private final JdbcTemplate jdbc;

    public AlertService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true when a new alert was written, false when an equal recent one exists */
    public boolean raise(String type, String severity, String username, String agent, String tool,
                         String details, int dedupeMinutes) {
        Integer recent = jdbc.queryForObject("""
                SELECT count(*) FROM alerts
                WHERE type = ? AND username IS NOT DISTINCT FROM ? AND tool IS NOT DISTINCT FROM ?
                  AND (type <> 'INJECTION' OR details = ?)
                  AND created_at > now() - make_interval(mins => ?)
                """, Integer.class, type, username, tool, details, dedupeMinutes);
        if (recent != null && recent > 0) {
            return false;
        }
        jdbc.update("""
                INSERT INTO alerts (type, severity, username, agent, tool, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """, type, severity, username, agent, tool, details);
        log.warn("ALERT {} [{}] user={} tool={}: {}", type, severity, username, tool, details);
        return true;
    }

    /** open = only alerts nobody has acknowledged yet. Newest first. */
    public List<Alert> list(boolean openOnly) {
        String sql = "SELECT * FROM alerts" + (openOnly ? " WHERE acknowledged_at IS NULL" : "")
                + " ORDER BY created_at DESC LIMIT 200";
        return jdbc.query(sql, MAPPER);
    }

    public Alert acknowledge(long id, String by) {
        int changed = jdbc.update("""
                UPDATE alerts SET acknowledged_by = ?, acknowledged_at = now()
                WHERE id = ? AND acknowledged_at IS NULL
                """, by, id);
        List<Alert> found = jdbc.query("SELECT * FROM alerts WHERE id = ?", MAPPER, id);
        if (found.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No alert " + id);
        }
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alert " + id + " was already acknowledged");
        }
        return found.get(0);
    }

    private static final RowMapper<Alert> MAPPER = (rs, i) -> new Alert(
            rs.getLong("id"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getString("type"),
            rs.getString("severity"),
            rs.getString("username"),
            rs.getString("agent"),
            rs.getString("tool"),
            rs.getString("details"),
            rs.getString("acknowledged_by"),
            rs.getObject("acknowledged_at", OffsetDateTime.class));
}
