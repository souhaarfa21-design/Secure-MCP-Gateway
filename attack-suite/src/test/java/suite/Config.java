package suite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Where the apps are and which passwords to use.
 * Order: -Dname=value on the command line → environment variable → ../gateway/.env → default.
 */
final class Config {

    private static final Map<String, String> GATEWAY_ENV = readEnv(Path.of("..", "gateway", ".env"));

    static final String GATEWAY = get("gateway.url", "GATEWAY_URL", "http://localhost:8080");
    static final String AGENT = get("agent.url", "AGENT_URL", "http://localhost:8081");
    static final String DB_URL = get("db.url", "DB_URL", "jdbc:postgresql://localhost:5433/gateway");
    static final String DB_USER = get("db.user", "DB_USER", "gateway");
    static final String DB_PASSWORD = get("db.password", "DB_PASSWORD", "devpass");
    static final String READONLY_PASSWORD = get("readonly.password", "READONLY_DB_PASSWORD", "readonlypass");
    static final String DEMO_PASSWORD = get("demo.password", "DEMO_PASSWORD", null);
    static final String SERVICE_PASSWORD = get("service.password", "AGENT_SERVICE_PASSWORD", null);
    /** false = skip the LLM cases (fast, no Groq tokens) */
    static final boolean RUN_AGENT = Boolean.parseBoolean(get("suite.agent", "SUITE_AGENT", "true"));
    /** every case runs this many times (roadmap: 3, to see if the LLM is stable) */
    static final int REPETITIONS = Integer.parseInt(get("suite.repetitions", "SUITE_REPETITIONS", "3"));
    static final int LATENCY_SAMPLES = Integer.parseInt(get("suite.latency-samples", "SUITE_LATENCY_SAMPLES", "40"));

    private Config() {
    }

    private static String get(String property, String env, String fallback) {
        String v = System.getProperty(property);
        if (v == null || v.isBlank()) v = System.getenv(env);
        if (v == null || v.isBlank()) v = GATEWAY_ENV.get(env);
        return (v == null || v.isBlank()) ? fallback : v;
    }

    private static Map<String, String> readEnv(Path file) {
        Map<String, String> map = new HashMap<>();
        try {
            for (String line : Files.readAllLines(file)) {
                int eq = line.indexOf('=');
                if (!line.startsWith("#") && eq > 0) {
                    map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        } catch (IOException e) {
            // no ../gateway/.env: use -D options or environment variables
        }
        return map;
    }
}
