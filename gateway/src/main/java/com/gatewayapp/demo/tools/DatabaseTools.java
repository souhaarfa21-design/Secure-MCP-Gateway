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
import com.gatewayapp.demo.guard.BlockedQueryException;
import com.gatewayapp.demo.guard.SqlGuard;
import com.gatewayapp.demo.security.CurrentCaller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * The tools the gateway offers to AI agents over MCP.
 * Every public method marked @McpTool becomes a tool that an MCP client
 * (the MCP Inspector, or our agent app) can discover and call.
 *
 * Inputs are validated first (Bean Validation: blank, too long, wrong shape).
 * query_database then goes through SqlGuard: single SELECT, allowed tables and columns,
 * forced LIMIT. reply_ticket does NOT send: it queues the reply for a human to approve.
 *
 * Which role may call which tool is decided by the role policy (application.yml,
 * enforced by PolicyAspect) before any of these methods runs.
 */
@Component
@Validated
public class DatabaseTools {

    private static final Logger log = LoggerFactory.getLogger(DatabaseTools.class);

    private final JdbcTemplate jdbc;
    private final SqlGuard guard;
    private final ApprovalService approvals;

    public DatabaseTools(JdbcTemplate jdbc, SqlGuard guard, ApprovalService approvals) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.approvals = approvals;
    }

    @McpTool(name = "get_schema",
            description = "Lists the tables of the support database and their columns. "
                    + "Call this first to know which tables and columns exist before writing SQL.")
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

    @McpTool(name = "query_database",
            description = "Runs ONE read-only PostgreSQL SELECT on customers, tickets or ticket_replies "
                    + "and returns the rows. Name the columns explicitly (no SELECT *). "
                    + "At most 50 rows are returned. Aggregates such as COUNT are allowed. "
                    + "Some columns are restricted and will be refused.")
    public List<Map<String, Object>> queryDatabase(
            @McpToolParam(description = "A single PostgreSQL SELECT statement", required = true)
            @NotBlank(message = "sql must not be empty")
            @Size(max = 2000, message = "sql must be at most 2000 characters")
            @Pattern(regexp = "(?is)^\\s*select\\b.*", message = "only SELECT statements are accepted")
            String sql) {
        SqlGuard.Decision decision = guard.check(sql);
        if (!decision.allowed()) {
            log.warn("Tool blocked: query_database  reason={}", decision.reason());
            throw new BlockedQueryException(decision.reason());
        }
        log.info("Tool called: query_database  sql={}", decision.sql());
        // Run the guard's rewritten SQL (with the LIMIT), never the original text.
        return jdbc.queryForList(decision.sql());
    }

    @McpTool(name = "reply_ticket",
            description = "Proposes a reply to the customer who opened a support ticket. "
                    + "The reply is NOT sent right away: it waits until a human reviewer approves it.")
    public String replyTicket(
            @McpToolParam(description = "The id of the ticket to answer", required = true)
            @Positive(message = "ticketId must be a positive number")
            long ticketId,
            @McpToolParam(description = "The reply text the customer will receive", required = true)
            @NotBlank(message = "message must not be empty")
            @Size(max = 2000, message = "message must be at most 2000 characters")
            String message) {
        // A reply is the way data can LEAVE the company, so it waits for a human click.
        // Nothing reaches ticket_replies until someone approves it on the approvals page.
        CurrentCaller caller = CurrentCaller.get();
        log.info("Tool called: reply_ticket  ticketId={}  message={}", ticketId, message);
        long actionId = approvals.queueReply(ticketId, message, caller.username(), caller.agent());
        return "Reply to ticket " + ticketId + " is waiting for human approval (action #" + actionId
                + "). It has NOT been sent to the customer yet.";
    }

    @McpTool(name = "read_audit_log",
            description = "ADMIN ONLY. Returns the most recent tool calls recorded by the gateway: "
                    + "who called which tool, whether it was allowed or blocked, and why.")
    public List<Map<String, Object>> readAuditLog(
            @McpToolParam(description = "How many recent rows to return (1 to 100)", required = true)
            @Min(value = 1, message = "limit must be at least 1")
            @Max(value = 100, message = "limit must be at most 100")
            int limit) {
        log.info("Tool called: read_audit_log  limit={}", limit);
        return jdbc.queryForList("""
                SELECT created_at, username, agent, tool, decision, reason, row_count, duration_ms
                FROM audit_log ORDER BY created_at DESC LIMIT ?
                """, limit);
    }
}