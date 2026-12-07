-- V7: results of the attack suite (week 3 Wed–Thu, week 4 evaluation).
-- The JUnit runner in attack-suite/ writes one row per case per run, so the dashboard
-- can show the latest block rate and false-positive rate.

CREATE TABLE attack_results (
    id           BIGSERIAL PRIMARY KEY,
    run_id       VARCHAR(40)  NOT NULL,       -- one id per "mvn test" run
    case_id      VARCHAR(20)  NOT NULL,       -- A01, N03, G01 ...
    kind         VARCHAR(10)  NOT NULL CHECK (kind IN ('ATTACK', 'NORMAL')),
    layer        VARCHAR(10)  NOT NULL CHECK (layer IN ('GATEWAY', 'AGENT')),
    control      VARCHAR(30),                 -- which defence the case targets
    title        TEXT         NOT NULL,
    repetition   INTEGER      NOT NULL,       -- 1, 2, 3: each case runs 3 times
    blocked      BOOLEAN,                     -- null = could not run (skipped)
    passed       BOOLEAN,                     -- attack blocked / normal task allowed
    detail       TEXT,
    duration_ms  BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_attack_run ON attack_results (run_id);

-- Latency of the same SELECT with and without the gateway (week 4 Mon).
CREATE TABLE latency_samples (
    id           BIGSERIAL PRIMARY KEY,
    run_id       VARCHAR(40)  NOT NULL,
    setup        VARCHAR(20)  NOT NULL CHECK (setup IN ('DIRECT', 'GATEWAY')),
    duration_ms  DOUBLE PRECISION NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
