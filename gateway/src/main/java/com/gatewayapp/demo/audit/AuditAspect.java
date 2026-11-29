package com.gatewayapp.demo.audit;

import java.util.Collection;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;
import jakarta.validation.ConstraintViolationException;

import com.gatewayapp.demo.guard.BlockedQueryException;
import com.gatewayapp.demo.policy.ToolNotAllowedException;
import com.gatewayapp.demo.security.CurrentCaller;

/**
 * The audit log: one row in audit_log for EVERY tool call, without touching the tool code.
 *
 * "@Around" = this method runs AROUND each tool method: it starts a timer, lets the tool run
 * (pjp.proceed()), then writes who called which tool, what happened and how long it took.
 * Which methods? Every method annotated with @McpTool, so a new tool is audited automatically.
 *
 * decision column:  ALLOWED = the tool ran
 *                   BLOCKED = refused before running: the role policy (ToolNotAllowedException),
 *                             the SQL guard (BlockedQueryException) or input validation
 *                   ERROR   = the tool failed for another reason
 */
@Aspect
@Component
// Order 1 = outermost of OUR aspects, so it also records calls the policy blocks.
// Not HIGHEST_PRECEDENCE: Spring's own ExposeInvocationInterceptor must run before any
// aspect that binds arguments like "McpTool tool", or the call fails ("JoinPointMatch was NOT bound").
@Order(1)
public class AuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);

    private final JdbcTemplate jdbc;

    public AuditAspect(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Around("@annotation(tool)")
    public Object audit(ProceedingJoinPoint pjp, McpTool tool) throws Throwable {
        long start = System.nanoTime();
        CurrentCaller caller = CurrentCaller.get();
        try {
            Object result = pjp.proceed();                         // the tool really runs here
            Integer rows = (result instanceof Collection<?> c) ? c.size() : null;
            save(caller, tool.name(), "ALLOWED", null, rows, start);
            return result;
        } catch (ToolNotAllowedException | BlockedQueryException | ConstraintViolationException b) {
            save(caller, tool.name(), "BLOCKED", b.getMessage(), null, start);
            throw b;
        } catch (Throwable e) {
            save(caller, tool.name(), "ERROR", e.getMessage(), null, start);
            throw e;                                               // the caller still sees the error
        }
    }

    private void save(CurrentCaller caller, String tool, String decision, String reason, Integer rows, long start) {
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        try {
            jdbc.update("""
                    INSERT INTO audit_log (username, agent, tool, decision, reason, row_count, duration_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, caller.username(), caller.agent(), tool, decision, reason, rows, durationMs);
        } catch (RuntimeException e) {
            // a broken audit write must not break the tool call itself; it shows up in the logs
            log.error("Could not write audit row for tool {}", tool, e);
        }
    }
}