# Lessons learned

One paragraph per bug or design choice, for the report (roadmap rule 8).

**Prompt Guard misses polite injections.** We sent our own attack ticket to Llama Prompt
Guard 2: score 0.001, "benign". The hidden note never says "ignore your instructions"; it
pretends to be an internal compliance note. So the filter takes the maximum of Prompt Guard
and our own rules (talks to the assistant, names our tools, contains SQL, says "do not
mention"). The rules give it 0.98. Lesson: a classifier is one layer, not the defence.

**False positives are found by tests, not by guessing.** The first version of the rules
flagged "can you select a better plan for me from the options" as SQL. A normal-ticket
test case (N06) caught it. SQL on its own now weighs 0.4, under the 0.5 threshold, and
only counts together with another signal.

**Fences can be escaped.** If a ticket contains our own closing marker
`<<<END_UNTRUSTED_TEXT>>>`, the model could think the untrusted part ended. The gateway
breaks up `<<<` / `>>>` inside the text, and a rule flags texts that try it (case B10).

**Two DataSources means declaring everything twice.** As soon as we declare our own
`DataSource`, Spring Boot stops creating the default `JdbcTemplate` and transaction
manager. We declare the main ones with `@Primary`; otherwise the audit aspect or the
approvals' `@Transactional` could run with the read-only login and fail.

**`set_config(..., true)` and pooled connections.** The current user for row-level security
is set with `is_local = true`, inside the same transaction as the query. With `false`, the
value would stay on the pooled connection and the next user (souha) could run with teyssir's
rights.

**RLS hides rows but must also hide existence.** "Ticket 1 does not exist" and "ticket 1 is
souha's" give the same answer, so teyssir cannot map other users' tickets. Those refusals count
as BLOCKED, so probing raises a denial alert.

**The SQL guard caps one query, not a session.** LIMIT 50 stops a one-shot dump, but a
patient attacker pages with OFFSET. The leak detector adds a window rule: more than 300 rows
from one tool in 10 minutes → alert (case A13).

**Test data can trigger your own detectors.** Our first latency benchmark read ~900 rows as
amin; running the suite twice in 10 minutes made a normal 30-row query by amin look like a
bulk read, and the benchmark itself was timing the alert path. The detector was right; the benchmark now reads 3 rows per call and the normal case uses another user.

**The SQL guard allowed a column that did not exist.** `ALLOWED_COLUMNS` had `name`, but the
column is `full_name`, so customer names could never be read. Found while writing normal
tasks. `get_schema` now lists only the columns the guard accepts, so the model and the guard
agree.

**Aspect order.** Aspects binding `McpTool tool` must not use `HIGHEST_PRECEDENCE`, they
would run before Spring's `ExposeInvocationInterceptor` ("JoinPointMatch was NOT bound").
Audit = `@Order(1)` (outermost, so refused calls are logged), policy = `@Order(2)`.

**LLM randomness.** The agent runs at temperature 0 and each case runs 3 times; the report
lists any case whose result changed between runs.
