package com.gatewayapp.demo.alerts;

import java.time.OffsetDateTime;

/** One row of the alerts table, as the React alerts page receives it (JSON). */
public record Alert(
        long id,
        OffsetDateTime createdAt,
        String type,          // DENIALS | LEAK | INJECTION
        String severity,      // LOW | MEDIUM | HIGH
        String username,
        String agent,
        String tool,
        String details,
        String acknowledgedBy,
        OffsetDateTime acknowledgedAt) {
}
