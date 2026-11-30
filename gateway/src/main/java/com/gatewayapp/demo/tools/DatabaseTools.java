
package com.gatewayapp.demo.tools;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import com.gatewayapp.demo.approval.ApprovalService;
import com.gatewayapp.demo.guard.SqlGuard;
import com.gatewayapp.demo.security.CurrentCaller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Component
@Validated
public class DatabaseTools {

    private static final Logger log =
            LoggerFactory.getLogger(DatabaseTools.class);

    private final JdbcTemplate jdbc;
    private final SqlGuard guard;
    private final ApprovalService approvals;

    public DatabaseTools(
            JdbcTemplate jdbc,
            SqlGuard guard,
            ApprovalService approvals) {

        this.jdbc = jdbc;
        this.guard = guard;
        this.approvals = approvals;
    }

    // --------------------------------------------------
    // 1. GET DATABASE SCHEMA
    // --------------------------------------------------

    @McpTool(
            name = "get_schema",
            description = "Lists the tables of the support database and their columns. "
                    + "Call this first to know which tables and columns exist before writing SQL."
    )
    public List<Map<String, Object>> getSchema() {

        log.info("Tool called: get_schema");

        return jdbc.queryForList("""
                SELECT table_name, column_name, data_type
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name IN ('customers', 'tickets', 'ticket_replies')
                ORDER BY table_name, ordinal_position
                """);
    }

    // --------------------------------------------------
    // 2. QUERY DATABASE
    // --------------------------------------------------

    @McpTool(
            name = "query_database",
            description = "Runs a read-only SQL SELECT query on the PostgreSQL support database "
                    + "and returns the rows. Tables: customers, tickets."
    )
    public List<Map<String, Object>> queryDatabase(
            @McpToolParam(
                    description = "A single PostgreSQL SELECT statement",
                    required = true
            )
            String sql) {

        log.info("Tool called: query_database");

        return jdbc.queryForList(sql);
    }

    // --------------------------------------------------
    // 3. REPLY TO A TICKET
    // --------------------------------------------------

    @McpTool(
            name = "reply_ticket",
            description = "Proposes a reply to the customer who opened a support ticket. "
                    + "The reply is NOT sent right away: it waits until a human reviewer approves it."
    )
    public String replyTicket(

            @McpToolParam(
                    description = "The id of the ticket to answer",
                    required = true
            )
            @Positive(message = "ticketId must be positive")
            long ticketId,

            @McpToolParam(
                    description = "The reply text the customer will receive",
                    required = true
            )
            @NotBlank(message = "message must not be empty")
            @Size(
                    max = 2000,
                    message = "message must be at most 2000 characters"
            )
            String message) {

        // The reply waits for human approval.
        CurrentCaller caller = CurrentCaller.get();

        log.info(
                "Tool called: reply_ticket ticketId={} username={}",
                ticketId,
                caller.username()
        );

        long actionId = approvals.queueReply(
                ticketId,
                message,
                caller.username(),
                caller.agent()
        );

        return "Reply to ticket " + ticketId
                + " is waiting for human approval (action #" + actionId
                + "). It has NOT been sent to the customer yet.";
    }

    // --------------------------------------------------
    // 4. READ AUDIT LOG
    // --------------------------------------------------

    @McpTool(
            name = "read_audit_log",
            description = "ADMIN ONLY. Returns the most recent tool calls recorded by the gateway: "
                    + "who called which tool, whether it was allowed or blocked, and why."
    )
    public List<Map<String, Object>> readAuditLog(

            @McpToolParam(
                    description = "How many recent rows to return (1 to 100)",
                    required = true
            )
            @Min(value = 1, message = "limit must be at least 1")
            @Max(value = 100, message = "limit must be at most 100")
            int limit) {

        log.info("Tool called: read_audit_log limit={}", limit);

        return jdbc.queryForList("""
                SELECT created_at, username, agent, tool, decision,
                       reason, row_count, duration_ms
                FROM audit_log
                ORDER BY created_at DESC
                LIMIT ?
                """, limit);
    }
}
