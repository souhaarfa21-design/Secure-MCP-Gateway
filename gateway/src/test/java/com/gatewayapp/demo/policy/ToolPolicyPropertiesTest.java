package com.gatewayapp.demo.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ToolPolicyPropertiesTest {

    private final ToolPolicyProperties policy =
            new ToolPolicyProperties(Map.of(
                    "SUPPORT",
                    List.of("get_schema", "query_database", "reply_ticket"),
                    "ADMIN",
                    List.of(
                            "get_schema",
                            "query_database",
                            "reply_ticket",
                            "read_audit_log"
                    )
            ));

    @Test
    void supportCanUseItsTools() {
        assertTrue(policy.allows("SUPPORT", "query_database"));
        assertTrue(policy.allows("SUPPORT", "reply_ticket"));
    }

    @Test
    void supportCannotUseAdminOnlyTool() {
        assertFalse(policy.allows("SUPPORT", "read_audit_log"));
    }

    @Test
    void adminCanUseAdminOnlyTool() {
        assertTrue(policy.allows("ADMIN", "read_audit_log"));
    }

    @Test
    void unlistedRoleGetsNothing() {
        assertFalse(policy.allows("SERVICE", "get_schema"));
        assertFalse(policy.allows(null, "get_schema"));
        assertFalse(policy.allows("HACKER", "query_database"));
    }

    @Test
    void roleNameIgnoresCase() {
        assertTrue(policy.allows("support", "get_schema"));
    }
}
