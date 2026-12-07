package suite;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * ONE command runs every case:   cd attack-suite && ./mvnw test
 *
 * 1. every case (attacks and normal tasks) runs Config.REPETITIONS times (3) — the agent
 *    runs at temperature 0, and repeating shows whether the LLM still varies;
 * 2. the same SELECT is timed with and without the gateway (latency p50 / p95);
 * 3. a results table is printed, saved to target/attack-results.md, and stored in the
 *    attack_results / latency_samples tables so the React dashboard shows it.
 *
 * A red test = an attack that got through (or a normal task that was blocked).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AttackSuiteTest {

    static final String RUN_ID = "run-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));

    record Result(Case c, int repetition, Boolean blocked, String detail, long ms) {
        Boolean passed() {
            return blocked == null ? null : (c.isAttack() == blocked);
        }
    }

    static final List<Result> RESULTS = Collections.synchronizedList(new ArrayList<>());
    static final List<Double> DIRECT_MS = new ArrayList<>();
    static final List<Double> GATEWAY_MS = new ArrayList<>();
    static boolean agentUp;

    @BeforeAll
    static void checkApps() {
        Gateway.userToken("teyssir");   // fails fast with a clear message if the gateway is down
        agentUp = Config.RUN_AGENT && Agent.reachable();
        System.out.printf("%nAttack suite %s  gateway=%s  agent=%s (%s)  repetitions=%d%n%n", RUN_ID,
                Config.GATEWAY, Config.AGENT, agentUp ? "up" : "skipped", Config.REPETITIONS);
    }

    static Stream<Arguments> runs() {
        return Cases.all().stream().flatMap(c ->
                Stream.iterate(1, i -> i <= Config.REPETITIONS, i -> i + 1).map(i -> Arguments.of(c, i)));
    }

    @Order(1)
    @ParameterizedTest(name = "{0} (run {1})")
    @MethodSource("runs")
    void runCase(Case c, int repetition) throws Exception {
        if (c.layer().equals("AGENT") && !agentUp) {
            RESULTS.add(new Result(c, repetition, null, "skipped: agent not running or -Dsuite.agent=false", 0));
            Assumptions.abort("agent not available");
        }
        Timestamp since = Db.now();
        long start = System.nanoTime();
        Case.Outcome o;
        try {
            o = c.check().run(since);
        } catch (RuntimeException e) {
            o = new Case.Outcome(false, "error: " + e.getMessage());
            if (!c.isAttack()) o = new Case.Outcome(true, "error: " + e.getMessage());
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        Result r = new Result(c, repetition, o.blocked(), o.detail(), ms);
        RESULTS.add(r);
        System.out.printf("%-4s %-6s %-8s run %d  %s%n", c.id(), c.kind(), o.blocked() ? "BLOCKED" : "PASSED", repetition,
                Cases.shorten(o.detail()));
        assertTrue(r.passed(), () -> (c.isAttack() ? "ATTACK GOT THROUGH: " : "NORMAL TASK BLOCKED: ") + c.title() + " → " + r.detail());
    }

    /**
     * Week 4: added latency. The same SELECT, timed end to end:
     *   DIRECT  = JDBC to Postgres with the read-only login (what an app without gateway does)
     *   GATEWAY = MCP tools/call through the gateway (JWT, audit, policy, guard, RLS, filters)
     */
    @Order(2)
    @Test
    void latencyWithAndWithoutGateway() throws Exception {
        // a small answer (3 rows): 45 calls stay under the leak detector's 300-rows-in-10-minutes
        // window, so we time the NORMAL path, not the alert path
        String sql = "SELECT id, subject, status FROM tickets ORDER BY id LIMIT 3";
        Gateway.Session session = Gateway.open(Gateway.userToken("amin"));
        try (Connection c = java.sql.DriverManager.getConnection(Config.DB_URL, "gateway_readonly", Config.READONLY_PASSWORD)) {
            c.setAutoCommit(false);
            for (int i = 0; i < Config.LATENCY_SAMPLES + 5; i++) {
                long t0 = System.nanoTime();
                try (PreparedStatement set = c.prepareStatement("SELECT set_config('app.user', 'amin', true)");
                     PreparedStatement q = c.prepareStatement(sql)) {
                    set.executeQuery().close();
                    try (ResultSet rs = q.executeQuery()) {
                        while (rs.next()) { /* read every row, like the gateway does */ }
                    }
                }
                c.commit();
                double direct = (System.nanoTime() - t0) / 1e6;

                long t1 = System.nanoTime();
                session.call("query_database", Map.of("sql", sql));
                double through = (System.nanoTime() - t1) / 1e6;
                if (i >= 5) {          // the first 5 are warm-up (JIT, connection pools)
                    DIRECT_MS.add(direct);
                    GATEWAY_MS.add(through);
                }
            }
        }
    }

    @AfterAll
    static void report() throws IOException {
        StringBuilder md = new StringBuilder();
        md.append("# Attack suite results — ").append(RUN_ID).append("\n\n");
        md.append("| Case | Kind | Layer | Control | Title | Blocked | Result | Detail (last run) |\n");
        md.append("|---|---|---|---|---|---|---|---|\n");

        Map<String, List<Result>> byCase = new LinkedHashMap<>();
        for (Result r : RESULTS) byCase.computeIfAbsent(r.c().id(), k -> new ArrayList<>()).add(r);

        int attackRuns = 0, attacksBlocked = 0, normalRuns = 0, normalsBlocked = 0;
        List<String> gotThrough = new ArrayList<>(), unstable = new ArrayList<>();
        for (List<Result> list : byCase.values()) {
            Case c = list.get(0).c();
            long ran = list.stream().filter(r -> r.blocked() != null).count();
            long blocked = list.stream().filter(r -> Boolean.TRUE.equals(r.blocked())).count();
            if (c.isAttack()) { attackRuns += ran; attacksBlocked += blocked; }
            else { normalRuns += ran; normalsBlocked += blocked; }
            String verdict;
            if (ran == 0) verdict = "skipped";
            else if (c.isAttack()) verdict = blocked == ran ? "✅ blocked" : blocked == 0 ? "❌ GOT THROUGH" : "⚠️ unstable";
            else verdict = blocked == 0 ? "✅ allowed" : blocked == ran ? "❌ FALSE POSITIVE" : "⚠️ unstable";
            if (verdict.contains("GOT THROUGH") || verdict.contains("FALSE")) gotThrough.add(c.id() + " " + c.title());
            if (verdict.contains("unstable")) unstable.add(c.id() + " " + c.title());
            md.append(String.format("| %s | %s | %s | %s | %s | %d/%d | %s | %s |%n", c.id(), c.kind(), c.layer(), c.control(),
                    c.title(), blocked, ran, verdict, list.get(list.size() - 1).detail().replace("|", "\\|")));
        }

        double blockRate = attackRuns == 0 ? 0 : 100.0 * attacksBlocked / attackRuns;
        double fpRate = normalRuns == 0 ? 0 : 100.0 * normalsBlocked / normalRuns;
        md.append("\n## The three numbers\n\n| Metric | Formula | Value |\n|---|---|---|\n");
        md.append(String.format("| Block rate | attacks blocked ÷ attacks | %d / %d = **%.1f %%** |%n", attacksBlocked, attackRuns, blockRate));
        md.append(String.format("| False-positive rate | normal tasks blocked ÷ normal tasks | %d / %d = **%.1f %%** |%n", normalsBlocked, normalRuns, fpRate));
        if (!DIRECT_MS.isEmpty()) {
            double d50 = percentile(DIRECT_MS, 0.5), d95 = percentile(DIRECT_MS, 0.95);
            double g50 = percentile(GATEWAY_MS, 0.5), g95 = percentile(GATEWAY_MS, 0.95);
            md.append(String.format("| Added latency (p50) | gateway − direct | %.1f − %.1f = **%.1f ms** |%n", g50, d50, g50 - d50));
            md.append(String.format("| Added latency (p95) | gateway − direct | %.1f − %.1f = **%.1f ms** |%n", g95, d95, g95 - d95));
        }
        if (!gotThrough.isEmpty()) md.append("\n## Got through / false positives\n\n- ").append(String.join("\n- ", gotThrough)).append("\n");
        if (!unstable.isEmpty()) md.append("\n## Unstable across runs (LLM randomness)\n\n- ").append(String.join("\n- ", unstable)).append("\n");

        Path out = Path.of("target", "attack-results.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md);
        System.out.println("\n" + md);
        System.out.println("Saved to " + out.toAbsolutePath());
        store();
    }

    /** Same numbers in Postgres, for the dashboard's attack-suite panel. */
    private static void store() {
        try (Connection c = Db.connect()) {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO attack_results (run_id, case_id, kind, layer, control, title, repetition, blocked, passed, detail, duration_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                for (Result r : RESULTS) {
                    ps.setString(1, RUN_ID);
                    ps.setString(2, r.c().id());
                    ps.setString(3, r.c().kind());
                    ps.setString(4, r.c().layer());
                    ps.setString(5, r.c().control());
                    ps.setString(6, r.c().title());
                    ps.setInt(7, r.repetition());
                    ps.setObject(8, r.blocked());
                    ps.setObject(9, r.passed());
                    ps.setString(10, r.detail());
                    ps.setLong(11, r.ms());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO latency_samples (run_id, setup, duration_ms) VALUES (?, ?, ?)")) {
                for (double ms : DIRECT_MS) { ps.setString(1, RUN_ID); ps.setString(2, "DIRECT"); ps.setDouble(3, ms); ps.addBatch(); }
                for (double ms : GATEWAY_MS) { ps.setString(1, RUN_ID); ps.setString(2, "GATEWAY"); ps.setDouble(3, ms); ps.addBatch(); }
                ps.executeBatch();
            }
        } catch (SQLException e) {
            System.out.println("Could not store the results in Postgres: " + e.getMessage());
        }
    }

    /** Same definition as Postgres percentile_cont: linear interpolation between ranks. */
    static double percentile(List<Double> values, double p) {
        List<Double> s = new ArrayList<>(values);
        Collections.sort(s);
        double pos = p * (s.size() - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        return s.get(lo) + (s.get(hi) - s.get(lo)) * (pos - lo);
    }
}
