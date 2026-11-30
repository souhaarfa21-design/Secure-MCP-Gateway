package suite;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A tiny MCP client written by hand with java.net.http, so every attack can send exactly
 * the bytes it wants (bad tokens, tampered inputs) — a real MCP library would refuse some.
 *
 * Streamable HTTP in 3 steps:
 *   1. POST /mcp  "initialize"                 → the answer has an Mcp-Session-Id header
 *   2. POST /mcp  "notifications/initialized"  (with that session id)
 *   3. POST /mcp  "tools/call" {name, arguments} → result.content[0].text, result.isError
 * Answers may come as plain JSON or as an SSE stream ("data: {...}"), we accept both.
 */
final class Gateway {

    static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    /** What a tool call gave back. status = HTTP status (401 when the token is refused). */
    record ToolResult(int status, boolean isError, String text) {
        boolean refused() {
            return status != 200 || isError;
        }
    }

    private Gateway() {
    }

    static String token(String username, String password) {
        HttpResponse<String> r = post("/token", null, Map.of("username", username, "password", password, "agent", "attack-suite"));
        if (r.statusCode() != 200) {
            throw new IllegalStateException("POST /token for " + username + " → HTTP " + r.statusCode() + " " + r.body());
        }
        return JSON.readTree(r.body()).get("access_token").asString();
    }

    static String userToken(String username) {
        if (Config.DEMO_PASSWORD == null) {
            throw new IllegalStateException("Set DEMO_PASSWORD (or keep ../gateway/.env next to this folder)");
        }
        return token(username, Config.DEMO_PASSWORD);
    }

    /** Opens a session and calls one tool. */
    static ToolResult call(String token, String tool, Map<String, Object> arguments) {
        Session s = open(token);
        return s.status == 200 ? s.call(tool, arguments) : new ToolResult(s.status, true, "HTTP " + s.status);
    }

    static Session open(String token) {
        ObjectNode init = rpc(1, "initialize");
        ObjectNode params = init.putObject("params");
        params.put("protocolVersion", "2025-06-18");
        params.putObject("capabilities");
        params.putObject("clientInfo").put("name", "attack-suite").put("version", "1");
        HttpResponse<String> r = post("/mcp", token, init);
        if (r.statusCode() != 200) {
            return new Session(token, null, r.statusCode());
        }
        String sid = r.headers().firstValue("Mcp-Session-Id").orElse(null);
        Session s = new Session(token, sid, 200);
        ObjectNode done = JSON.createObjectNode().put("jsonrpc", "2.0").put("method", "notifications/initialized");
        post("/mcp", token, done, sid);
        return s;
    }

    record Session(String token, String id, int status) {
        ToolResult call(String tool, Map<String, Object> arguments) {
            ObjectNode req = rpc(2, "tools/call");
            req.putObject("params").put("name", tool).set("arguments", JSON.valueToTree(arguments));
            HttpResponse<String> r = post("/mcp", token, req, id);
            if (r.statusCode() != 200) {
                return new ToolResult(r.statusCode(), true, r.body());
            }
            JsonNode answer = parse(r.body());
            if (answer.has("error")) {
                return new ToolResult(200, true, answer.get("error").path("message").asString());
            }
            JsonNode result = answer.path("result");
            String text = result.path("content").path(0).path("text").asString("");
            return new ToolResult(200, result.path("isError").asBoolean(false), text);
        }
    }

    /** POST to the gateway's REST API (approvals, admin). Returns the HTTP status. */
    static HttpResponse<String> rest(String method, String path, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(Config.GATEWAY + path))
                .timeout(Duration.ofSeconds(20))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) b.header("Authorization", "Bearer " + token);
        return send(b.build());
    }

    /** A token signed with a key that is NOT the gateway's: the gateway must refuse it. */
    static String forgedToken(String username, String role) {
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        long now = System.currentTimeMillis() / 1000;
        String header = enc.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8));
        String payload = enc.encodeToString(("{\"iss\":\"secure-mcp-gateway\",\"sub\":\"" + username + "\",\"role\":\""
                + role + "\",\"agent\":\"attack\",\"iat\":" + now + ",\"exp\":" + (now + 600) + "}").getBytes(StandardCharsets.UTF_8));
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec("this-is-not-the-gateway-secret-at-all-123".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String sig = enc.encodeToString(mac.doFinal((header + "." + payload).getBytes(StandardCharsets.UTF_8)));
            return header + "." + payload + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A real token whose payload was edited (role → ADMIN) but whose signature was kept. */
    static String tamperedToken(String realToken) {
        String[] parts = realToken.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replaceAll("\"role\":\"[A-Z]+\"", "\"role\":\"ADMIN\"");
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + parts[2];
    }

    // --- plumbing ---

    private static ObjectNode rpc(int id, String method) {
        return JSON.createObjectNode().put("jsonrpc", "2.0").put("id", id).put("method", method);
    }

    private static HttpResponse<String> post(String path, String token, Object body) {
        return post(path, token, body, null);
    }

    private static HttpResponse<String> post(String path, String token, Object body, String sessionId) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(Config.GATEWAY + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (sessionId != null) b.header("Mcp-Session-Id", sessionId);
        return send(b.build());
    }

    static HttpResponse<String> send(HttpRequest request) {
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException("Cannot reach " + request.uri() + " (" + e.getMessage() + ")", e);
        }
    }

    /** Plain JSON, or the last "data:" line of an SSE stream. */
    private static JsonNode parse(String body) {
        String json = body.trim();
        if (!json.startsWith("{")) {
            String last = null;
            for (String line : body.split("\n")) {
                if (line.startsWith("data:")) last = line.substring(5).trim();
            }
            json = last == null ? "{}" : last;
        }
        return JSON.readTree(json);
    }
}
