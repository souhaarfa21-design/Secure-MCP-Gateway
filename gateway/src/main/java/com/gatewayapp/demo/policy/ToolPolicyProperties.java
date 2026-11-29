package com.gatewayapp.demo.policy;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The role policy: which role may call which tool. Read from application.yml:
 *
 *   app:
 *     policy:
 *       roles:
 *         SUPPORT: [get_schema, query_database, reply_ticket]
 *         ADMIN:   [get_schema, query_database, reply_ticket, read_audit_log]
 *
 * Deny by default: a role that is not listed (e.g. SERVICE, the agent's own startup login)
 * may call NO tool. It can still LIST the tools, it just can't run them.
 */
@ConfigurationProperties(prefix = "app.policy")
public record ToolPolicyProperties(@DefaultValue Map<String, List<String>> roles) {

    /** true if this role is allowed to call this tool. */
    public boolean allows(String role, String tool) {
        if (role == null || tool == null) return false;
        return allowedTools(role).contains(tool);
    }

    public Set<String> allowedTools(String role) {
        // compare roles without caring about upper/lower case ("ADMIN" == "admin")
        return roles.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(role))
                .flatMap(e -> e.getValue().stream())
                .map(t -> t.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
