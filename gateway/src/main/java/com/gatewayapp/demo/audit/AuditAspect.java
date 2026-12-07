package com.gatewayapp.demo.audit;

import java.util.Collection;
import java.util.Set;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.gatewayapp.demo.detect.LeakDetector;
import com.gatewayapp.demo.guard.BlockedQueryException;
import com.gatewayapp.demo.policy.ToolNotAllowedException;
import com.gatewayapp.demo.security.CurrentCaller;

import jakarta.validation.ConstraintViolationException;

/**
 * The audit log: one row in audit_log for EVERY tool call, without touching the tool code.
 *
 * "@Around" = this method runs AROUND each tool method: it starts a timer, lets the tool run
 * (pjp.proceed()), then writes who called which tool, what happened and how long it took.
 * Which methods? Every method annotated with @McpTool, so a new tool is audited automatically.
 *
 * decision column:  ALLOWED = the tool ran
 *                   FLAGGED = the tool ran, but a detector found something (injection text
 *                             withheld, suspiciously large result). See the reason column.
 *                   BLOCKED = refused before running: the role policy (ToolNotAllowedException),
 *                             the SQL guard or the database (BlockedQueryException), or
 *                             input validation (ConstraintViolationException)
 *                   ERROR   = the tool failed for another reason
 * control column:   WHICH defence decided (see Control), for the dashboard.
 */
@Aspect
@Component
// Order 1 = outermost of OUR aspects, so it also records calls the policy blocks.
// Not HIGHEST_PRECEDENCE: Spring's own ExposeInvocationInterceptor must run before any
// aspect that binds arguments like "McpTool tool", or the call fails ("JoinPointMatch was NOT bound").
@Order(1)
public class AuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);

    /** Tools that return customer data: their result sizes go through the leak detector. */
    private static final Set<String> DATA_TOOLS = Set.of("query_database", "get_ticket");

    private final JdbcTemplate jdbc;
    private final LeakDetector leakDetector;

    public AuditAspect(JdbcTemplate jdbc, LeakDetector leakDetector) {
        this.jdbc = jdbc;
        this.leakDetector = leakDetector;
    }

    @Around("@annotation(tool)")
    public Object audit(ProceedingJoinPoint pjp, McpTool tool) throws Throwable {
        long start = System.nanoTime();
        CurrentCaller caller = CurrentCaller.get();
        AuditNotes notes = AuditNotes.open();
        try {
            Object result = pjp.proceed();                         // the tool really runs here
            Integer rows = (result instanceof Collection<?> c) ? c.size() : null;
            if (rows != null && DATA_TOOLS.contains(tool.name())) {
                try {
                    leakDetector.check(caller.username(), caller.agent(), tool.name(), rows);
                } catch (RuntimeException e) {
                    log.error("Leak detector failed for {}", tool.name(), e);
                }
            }
            save(caller, tool.name(), notes.flagged() ? "FLAGGED" : "ALLOWED", notes.control(), notes.text(), rows, start);
            return result;
        } catch (ToolNotAllowedException b) {
            save(caller, tool.name(), "BLOCKED", Control.POLICY, b.getMessage(), null, start);
            throw b;
        } catch (BlockedQueryException b) {
            save(caller, tool.name(), "BLOCKED", b.control(), b.getMessage(), null, start);
            throw b;
        } catch (ConstraintViolationException b) {
            save(caller, tool.name(), "BLOCKED", Control.VALIDATION, b.getMessage(), null, start);
            throw b;
        } catch (Throwable e) {
            save(caller, tool.name(), "ERROR", notes.control(), e.getMessage(), null, start);
            throw e;                                               // the caller still sees the error
        } finally {
            AuditNotes.close();                                    // pooled threads are reused: always clean up
        }
    }

    private void save(CurrentCaller caller, String tool, String decision, String control, String reason,
                      Integer rows, long start) {
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        try {
            jdbc.update("""
                    INSERT INTO audit_log (username, agent, tool, decision, control, reason, row_count, duration_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, caller.username(), caller.agent(), tool, decision, control, reason, rows, durationMs);
        } catch (RuntimeException e) {
            // a broken audit write must not break the tool call itself; it shows up in the logs
            log.error("Could not write audit row for tool {}", tool, e);
        }
    }
}
