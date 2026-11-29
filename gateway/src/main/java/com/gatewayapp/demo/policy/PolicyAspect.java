package com.gatewayapp.demo.policy;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.gatewayapp.demo.security.CurrentCaller;

/**
 * Enforces the role policy (application.yml → ToolPolicyProperties) on EVERY tool call.
 *
 * Order: the AuditAspect runs first (order 1) and wraps this one, so a refused
 * call still gets its audit row, with decision = BLOCKED and the reason.
 * The tool method itself never runs when the role is not allowed.
 */
@Aspect
@Component
@Order(2)   // inside the AuditAspect (order 1)
public class PolicyAspect {

    private static final Logger log = LoggerFactory.getLogger(PolicyAspect.class);

    private final ToolPolicyProperties policy;

    public PolicyAspect(ToolPolicyProperties policy) {
        this.policy = policy;
    }

    @Around("@annotation(tool)")
    public Object enforce(ProceedingJoinPoint pjp, McpTool tool) throws Throwable {
        CurrentCaller caller = CurrentCaller.get();
        if (!policy.allows(caller.role(), tool.name())) {
            log.warn("Policy blocked: user={} role={} tool={}", caller.username(), caller.role(), tool.name());
            throw new ToolNotAllowedException(
                    "Role " + caller.role() + " is not allowed to use the tool " + tool.name());
        }
        return pjp.proceed();
    }
}
