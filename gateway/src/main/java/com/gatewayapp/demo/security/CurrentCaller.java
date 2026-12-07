package com.gatewayapp.demo.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Who is making the current request, read from the JWT that Spring Security already checked.
 *
 *   username = "sub" claim   (teyssir, admin, support-agent ...)
 *   role     = "role" claim  (SUPPORT, ADMIN, SERVICE)
 *   agent    = "agent" claim (which AI agent is acting for that user)
 *
 * Used by the audit log, the role policy and the approval queue, so they all agree on "who".
 */
public record CurrentCaller(String username, String role, String agent) {

    public static CurrentCaller get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            return new CurrentCaller(jwt.getName(),
                    jwt.getToken().getClaimAsString("role"),
                    jwt.getToken().getClaimAsString("agent"));
        }
        return new CurrentCaller("anonymous", null, null);
    }
}
