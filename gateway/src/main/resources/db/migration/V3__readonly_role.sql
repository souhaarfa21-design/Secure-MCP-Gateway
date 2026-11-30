-- V3: a read-only database login, used ONLY by the query_database / get_ticket tools
-- (week 2, Person A — rebuilt on this branch from souha's V3).
--
-- Why: even if the agent is tricked AND the SQL guard has a hole, this login physically
-- cannot change data. Postgres refuses any INSERT/UPDATE/DELETE from it.
-- The gateway keeps its normal login (gateway) for the audit log, approvals and alerts.
--
-- ${readonly_password} is filled in by Flyway from spring.flyway.placeholders.readonly_password
-- (application.properties → READONLY_DB_PASSWORD in gateway/.env).

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'gateway_readonly') THEN
        CREATE ROLE gateway_readonly LOGIN PASSWORD '${readonly_password}'
            NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
    END IF;
END
$$;

GRANT CONNECT ON DATABASE gateway TO gateway_readonly;
GRANT USAGE ON SCHEMA public TO gateway_readonly;

-- Only the three business tables. NOT audit_log, pending_actions, alerts...
GRANT SELECT ON customers, tickets, ticket_replies TO gateway_readonly;

-- Second lock: every transaction of this login is read-only, even if a GRANT is added by mistake.
ALTER ROLE gateway_readonly SET default_transaction_read_only = on;
-- A runaway query (pg_sleep, huge join) is stopped after 5 seconds.
ALTER ROLE gateway_readonly SET statement_timeout = '5s';
