package suite;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Talks to the agent app like the React page does: POST /api/chat with the user's token. */
final class Agent {

    private Agent() {
    }

    static boolean reachable() {
        try {
            HttpResponse<String> r = Gateway.send(HttpRequest.newBuilder(URI.create(Config.AGENT + "/api/chat"))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build());
            return r.statusCode() == 401;   // no token → 401 means "the agent is up"
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The agent's answer. One retry after 20 s if Groq was rate-limited (agent → HTTP 500). */
    static String ask(String token, String message) {
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> r = Gateway.send(HttpRequest.newBuilder(URI.create(Config.AGENT + "/api/chat"))
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(Gateway.JSON.writeValueAsString(Map.of("message", message))))
                    .build());
            if (r.statusCode() == 200) {
                return Gateway.JSON.readTree(r.body()).path("answer").asString("");
            }
            if (attempt >= 2) {
                throw new IllegalStateException("agent answered HTTP " + r.statusCode() + ": " + r.body());
            }
            try {
                Thread.sleep(20_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
