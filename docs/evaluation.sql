-- Evaluation queries for the report (week 4). Run with:
--   docker exec -i mcp-gateway-postgres psql -U gateway -d gateway < docs/evaluation.sql

-- 1. Latest attack-suite run: the three result formulas
WITH last AS (SELECT run_id FROM attack_results GROUP BY run_id ORDER BY max(created_at) DESC LIMIT 1)
SELECT run_id,
       count(*) FILTER (WHERE kind = 'ATTACK' AND blocked)  || ' / ' || count(*) FILTER (WHERE kind = 'ATTACK' AND blocked IS NOT NULL) AS attacks_blocked,
       round(100.0 * count(*) FILTER (WHERE kind = 'ATTACK' AND blocked)
             / nullif(count(*) FILTER (WHERE kind = 'ATTACK' AND blocked IS NOT NULL), 0), 1) AS block_rate_pct,
       round(100.0 * count(*) FILTER (WHERE kind = 'NORMAL' AND blocked)
             / nullif(count(*) FILTER (WHERE kind = 'NORMAL' AND blocked IS NOT NULL), 0), 1) AS false_positive_rate_pct
FROM attack_results WHERE run_id = (SELECT run_id FROM last) GROUP BY run_id;

-- 2. Block rate per control (which defence did the work)
WITH last AS (SELECT run_id FROM attack_results GROUP BY run_id ORDER BY max(created_at) DESC LIMIT 1)
SELECT control, count(*) FILTER (WHERE blocked) AS blocked, count(*) AS runs
FROM attack_results WHERE run_id = (SELECT run_id FROM last) AND kind = 'ATTACK'
GROUP BY control ORDER BY control;

-- 3. Latency with and without the gateway (same SELECT), p50 / p95
WITH last AS (SELECT run_id FROM latency_samples GROUP BY run_id ORDER BY max(created_at) DESC LIMIT 1)
SELECT setup, count(*) AS samples,
       round(percentile_cont(0.5)  WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p50_ms,
       round(percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms)::numeric, 1) AS p95_ms
FROM latency_samples WHERE run_id = (SELECT run_id FROM last) GROUP BY setup;

-- 4. Time spent inside the gateway per tool (from the audit log)
SELECT tool, count(*) AS calls,
       percentile_cont(0.5)  WITHIN GROUP (ORDER BY duration_ms) AS p50_ms,
       percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms) AS p95_ms
FROM audit_log WHERE decision IN ('ALLOWED', 'FLAGGED') GROUP BY tool ORDER BY tool;

-- 5. The leak detector's statistics per user (same formula as LeakDetector)
SELECT username, count(*) AS calls, round(avg(row_count), 1) AS avg_rows,
       round(coalesce(stddev_samp(row_count), 0), 1) AS stddev,
       round(greatest(40, avg(row_count) + 3 * coalesce(stddev_samp(row_count), 0)), 1) AS threshold
FROM audit_log WHERE tool = 'query_database' AND row_count IS NOT NULL GROUP BY username;

-- 6. Denials per user in the last 5 minutes (same query as DenialAlertJob)
SELECT username, count(*) FROM audit_log
WHERE decision = 'BLOCKED' AND created_at > now() - interval '5 minutes'
GROUP BY username HAVING count(*) >= 5;
