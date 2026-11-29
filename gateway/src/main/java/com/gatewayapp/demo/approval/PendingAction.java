package com.gatewayapp.demo.approval;

import java.time.OffsetDateTime;

/**
 * One row of pending_actions, as the approvals page sees it.
 * customerName / customerEmail say WHO would receive the reply, so the reviewer can spot
 * a reply going to the wrong person (e.g. the attacker who wrote the injected ticket).
 */
public record PendingAction(
        long id,
        String tool,
        long ticketId,
        String ticketSubject,
        String customerName,
        String customerEmail,
        String body,
        String requestedBy,
        String agent,
        String status,
        OffsetDateTime createdAt,
        String decidedBy,
        OffsetDateTime decidedAt) {
}
