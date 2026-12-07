package com.gatewayapp.demo.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The admin API behind the React dashboard (week 3 Tue + week 4). ADMIN only (/api/admin/**).
 * All numbers come straight from the audit log with SQL, so the dashboard and the report
 * show the same figures.
 *
 *   GET /api/admin/stats?hours=24   summary row, calls per hour, blocks by control,
 *                                   leak chart, latency per tool, latest attack-suite run
 *   GET /api/admin/audit?limit=50   the most recent audit rows (table under the charts)
 */
@RestController
@RequestMapping("/api/admin")
public class StatsController {

    private final JdbcTemplate jdbc;

    public StatsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestParam(defaultValue = "24") int hours) {
        if (hours < 1 || hours > 24 * 30) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "hours must be between 1 and 720");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("hours", hours);
        out.put("summary", summary(hours));
        out.put("callsPerHour", callsPerHour(hours));
        out.put("blocksByControl", jdbc.queryForList("""
                SELECT coalesce(control, 'OTHER') AS control,
                       count(*) FILTER (WHERE decision = 'BLOCKED') AS blocked,
                       count(*) FILTER (WHERE decision = 'FLAGGED') AS flagged
                FROM audit_log
                WHERE decision IN ('BLOCKED', 'FLAGGED') AND created_at > now() - make_interval(hours => ?)
                GROUP BY 1 ORDER BY count(*) DESC
                """, hours));
        out.put("leak", leak(hours));
        out.put("latencyByTool", jdbc.queryForList("""
                SELECT tool, count(*) AS calls,
                       round(percentile_cont(0.5)  WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p50,
                       round(percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p95
                FROM audit_log
                WHERE decision IN ('ALLOWED', 'FLAGGED') AND created_at > now() - make_interval(hours => ?)
                GROUP BY tool ORDER BY tool
                """, hours));
        out.put("attackSuite", attackSuite());
        return out;
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> audit(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 500");
        }
        return jdbc.queryForList("""
                SELECT id, created_at, username, agent, tool, decision, control, reason, row_count, duration_ms
                FROM audit_log ORDER BY id DESC LIMIT ?
                """, limit);
    }

    private Map<String, Object> summary(int hours) {
        Map<String, Object> s = new LinkedHashMap<>(jdbc.queryForMap("""
                SELECT count(*)                                     AS calls,
                       count(*) FILTER (WHERE decision = 'ALLOWED') AS allowed,
                       count(*) FILTER (WHERE decision = 'BLOCKED') AS blocked,
                       count(*) FILTER (WHERE decision = 'FLAGGED') AS flagged,
                       count(*) FILTER (WHERE decision = 'ERROR')   AS errors,
                       count(DISTINCT username)                     AS users,
                       round(coalesce(percentile_cont(0.5)  WITHIN GROUP (ORDER BY duration_ms), 0)::numeric, 1) AS p50,
                       round(coalesce(percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms), 0)::numeric, 1) AS p95
                FROM audit_log WHERE created_at > now() - make_interval(hours => ?)
                """, hours));
        s.put("openAlerts", jdbc.queryForObject("SELECT count(*) FROM alerts WHERE acknowledged_at IS NULL", Long.class));
        s.put("pendingApprovals", jdbc.queryForObject("SELECT count(*) FROM pending_actions WHERE status = 'PENDING'", Long.class));
        return s;
    }

    /** One point per hour, including empty hours, so the line chart has no gaps. */
    private List<Map<String, Object>> callsPerHour(int hours) {
        return jdbc.queryForList("""
                SELECT to_char(h.hour, 'YYYY-MM-DD"T"HH24:00') AS hour,
                       count(a.id) FILTER (WHERE a.decision = 'ALLOWED') AS allowed,
                       count(a.id) FILTER (WHERE a.decision = 'BLOCKED') AS blocked,
                       count(a.id) FILTER (WHERE a.decision = 'FLAGGED') AS flagged,
                       count(a.id) FILTER (WHERE a.decision = 'ERROR')   AS errors
                FROM generate_series(date_trunc('hour', now()) - make_interval(hours => ? - 1),
                                     date_trunc('hour', now()), interval '1 hour') AS h(hour)
                LEFT JOIN audit_log a ON date_trunc('hour', a.created_at) = h.hour
                GROUP BY h.hour ORDER BY h.hour
                """, hours);
    }

    /**
     * Leak chart: the size of each data-tool result, next to that user's 3-sigma threshold
     * (the same avg() and stddev_samp() the LeakDetector uses).
     */
    private Map<String, Object> leak(int hours) {
        Map<String, Object> leak = new LinkedHashMap<>();
        leak.put("points", jdbc.queryForList("""
                SELECT id, created_at, username, tool, row_count AS rows, decision = 'FLAGGED' AS flagged
                FROM audit_log
                WHERE tool IN ('query_database', 'get_ticket') AND row_count IS NOT NULL
                  AND created_at > now() - make_interval(hours => ?)
                ORDER BY id DESC LIMIT 300
                """, hours));
        leak.put("thresholds", jdbc.queryForList("""
                SELECT username, count(*) AS samples,
                       round(avg(row_count)::numeric, 1) AS avg,
                       round(coalesce(stddev_samp(row_count), 0)::numeric, 1) AS stddev,
                       round(greatest(40, avg(row_count) + 3 * coalesce(stddev_samp(row_count), 0))::numeric, 1) AS threshold
                FROM audit_log
                WHERE tool = 'query_database' AND row_count IS NOT NULL AND decision IN ('ALLOWED', 'FLAGGED')
                  AND created_at > now() - interval '30 days'
                GROUP BY username ORDER BY username
                """));
        return leak;
    }

    /** The latest run of attack-suite/ (JUnit), with the three result formulas. */
    private Map<String, Object> attackSuite() {
        List<String> last = jdbc.queryForList(
                "SELECT run_id FROM attack_results GROUP BY run_id ORDER BY max(created_at) DESC LIMIT 1", String.class);
        Map<String, Object> suite = new LinkedHashMap<>();
        if (last.isEmpty()) {
            suite.put("runId", null);
            return suite;
        }
        String run = last.get(0);
        suite.put("runId", run);
        suite.putAll(jdbc.queryForMap("""
                SELECT max(created_at) AS finished_at,
                       count(*) FILTER (WHERE kind = 'ATTACK' AND blocked IS NOT NULL)      AS attack_runs,
                       count(*) FILTER (WHERE kind = 'ATTACK' AND blocked)                  AS attacks_blocked,
                       count(*) FILTER (WHERE kind = 'NORMAL' AND blocked IS NOT NULL)      AS normal_runs,
                       count(*) FILTER (WHERE kind = 'NORMAL' AND blocked)                  AS normals_blocked,
                       round(100.0 * count(*) FILTER (WHERE kind = 'ATTACK' AND blocked)
                             / nullif(count(*) FILTER (WHERE kind = 'ATTACK' AND blocked IS NOT NULL), 0), 1) AS block_rate,
                       round(100.0 * count(*) FILTER (WHERE kind = 'NORMAL' AND blocked)
                             / nullif(count(*) FILTER (WHERE kind = 'NORMAL' AND blocked IS NOT NULL), 0), 1) AS false_positive_rate
                FROM attack_results WHERE run_id = ?
                """, run));
        suite.put("cases", jdbc.queryForList("""
                SELECT case_id, kind, layer, control, title,
                       count(*) FILTER (WHERE blocked)        AS blocked_runs,
                       count(*) FILTER (WHERE blocked IS NOT NULL) AS runs,
                       bool_and(passed)                       AS passed
                FROM attack_results WHERE run_id = ?
                GROUP BY case_id, kind, layer, control, title ORDER BY case_id
                """, run));
        suite.put("latency", jdbc.queryForList("""
                SELECT setup, count(*) AS samples,
                       round(percentile_cont(0.5)  WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p50,
                       round(percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p95
                FROM latency_samples WHERE run_id = ? GROUP BY setup ORDER BY setup
                """, run));
        return suite;
    }
}
