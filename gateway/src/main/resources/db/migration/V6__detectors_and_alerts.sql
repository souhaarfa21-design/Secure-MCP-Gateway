-- V6: week 3 detectors.
--
--  audit_log.control  which defence decided (POLICY, VALIDATION, SQL_GUARD, INJECTION_FILTER,
--                     LEAK_DETECTOR, APPROVAL). The dashboard groups blocks by it.
--  alerts             things a human should look at: a burst of denials (Person B),
--                     a suspiciously large read (Person A), a ticket flagged as injection.
--  injection_scans    cache of Prompt Guard scores, so the same ticket text is sent to Groq once.

ALTER TABLE audit_log ADD COLUMN control VARCHAR(30);
CREATE INDEX idx_audit_user_tool ON audit_log (username, tool, created_at);
CREATE INDEX idx_audit_decision  ON audit_log (decision, created_at);

CREATE TABLE alerts (
    id               BIGSERIAL PRIMARY KEY,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    type             VARCHAR(30) NOT NULL CHECK (type IN ('DENIALS', 'LEAK', 'INJECTION')),
    severity         VARCHAR(10) NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    username         VARCHAR(60),
    agent            VARCHAR(60),
    tool             VARCHAR(80),
    details          TEXT        NOT NULL,
    acknowledged_by  VARCHAR(60),
    acknowledged_at  TIMESTAMPTZ
);
CREATE INDEX idx_alerts_open ON alerts (acknowledged_at, created_at);

CREATE TABLE injection_scans (
    text_hash   CHAR(64)    PRIMARY KEY,           -- sha-256 of the text, hex
    score       DOUBLE PRECISION NOT NULL,         -- 0 = benign … 1 = injection
    guard_score DOUBLE PRECISION,                  -- Prompt Guard's own score (null = not reachable)
    rule_score  DOUBLE PRECISION NOT NULL,         -- our local rules' score
    flagged     BOOLEAN     NOT NULL,
    reasons     TEXT,
    scanned_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Fill "control" for the rows written before this column existed (week 2 rows).
UPDATE audit_log SET control = 'POLICY'     WHERE decision = 'BLOCKED' AND control IS NULL AND reason LIKE 'Role % is not allowed%';
UPDATE audit_log SET control = 'VALIDATION' WHERE decision = 'BLOCKED' AND control IS NULL AND reason LIKE '%must %';
UPDATE audit_log SET control = 'SQL_GUARD'  WHERE decision = 'BLOCKED' AND control IS NULL;
