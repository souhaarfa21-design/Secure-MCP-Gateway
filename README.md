# Secure MCP Gateway

One secure door that an AI support agent must go through to touch company data — and the
attack suite that proves it stops prompt-injection, privilege escalation and data leaks.

```
React (5173) ──► Agent app (8081) ──MCP + user's JWT──► Gateway (8080) ──► Postgres (5433)
                 Spring AI ChatClient                    checks, logs,      customers, tickets,
                 Groq LLM, temperature 0                 alerts             audit_log, alerts
```

The agent never touches the database. Every tool call goes through the gateway, which runs
its checks in order and writes one audit row per call. Details: [docs/architecture.md](docs/architecture.md).

## What the gateway checks, in order

| # | Control | Owner | Where |
|---|---|---|---|
| 1 | JWT on every request (HS256, expiry, issuer) — bad token → 401 | B | `security/`, `config/SecurityConfig` |
| 2 | Audit log: who, which agent, which tool, decision, control, duration | both | `audit/AuditAspect` |
| 3 | Role policy: role → allowed tools (deny by default) | B | `application.yml`, `policy/` |
| 4 | Bean Validation on tool inputs | both | `tools/DatabaseTools` |
| 5 | SQL guard (JSqlParser): one SELECT, allowed tables/columns, forced LIMIT 50 | A | `guard/SqlGuard` |
| 6 | Read-only DB login + row-level security (`set_config` per transaction) | A | `V3`, `V4`, `tools/ReadOnlyQueryService` |
| 7 | Injection filter: Prompt Guard 2 (Groq) + local rules; untrusted text fenced | B | `injection/` |
| 8 | Leak detector: avg + 3×stddev per user/tool, fixed cap, 10-minute bulk window | A | `detect/` |
| 9 | Approval queue: `reply_ticket` only queues; an ADMIN (not the requester) approves | B | `approval/` |
| 10 | Denial alerts: ≥ 5 blocked calls in 5 min → alert (`@Scheduled`) | B | `alerts/DenialAlertJob` |

## Run it

Needs Docker, Java 21 (`JAVA_HOME=~/.jdks/ms-21.0.11` on our laptops) and Node 20+.

```bash
docker compose up -d                                   # Postgres on 5433
cp gateway/.env.example gateway/.env                   # fill in the values
cp agent/.env.example agent/.env                       # same GROQ_API_KEY / passwords
(cd gateway  && ./mvnw spring-boot:run)                # 8080, runs Flyway V1…V7 + seed data
(cd agent    && ./mvnw spring-boot:run)                # 8081
(cd frontend && npm install && npm run dev)            # http://localhost:5173
```

Sign in as `teyssir`/`souha`/`amin` (SUPPORT) or `admin` with `DEMO_PASSWORD`.
Admin pages: **Approvals**, **Audit dashboard**, **Alerts**.

## Attack suite and evaluation

```bash
cd attack-suite && ./mvnw test                         # apps must be running
./mvnw test -Dsuite.agent=false                        # only the deterministic gateway cases
./mvnw test -Dgateway.url=http://localhost:18080 -Dagent.url=http://localhost:18081
```

49 cases (29 attacks + 12 normal tasks on the gateway, 5 attacks + 3 normal tasks through the
LLM agent), each run 3 times. It prints the results table with block rate, false-positive
rate and added latency (p50/p95), saves it to `attack-suite/target/attack-results.md`, and
stores it in Postgres for the dashboard. SQL for the report numbers: [docs/evaluation.sql](docs/evaluation.sql).
Latest results: [docs/results.md](docs/results.md).

## Docs

- [Architecture and attack flow](docs/architecture.md)
- [Threat model](docs/threat-model.md)
- [Tool contract](docs/tool-contract.md)
- [Lessons learned](docs/lessons-learned.md)
- [Before demo](docs/before-demo/) — the Nov 20 leak, recorded before any defence existed
