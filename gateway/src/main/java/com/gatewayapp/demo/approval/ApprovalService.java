package com.gatewayapp.demo.approval;

import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The approval queue: writes wait for a human.
 *
 *  queueReply  → called by the reply_ticket tool. Saves a PENDING row, sends nothing.
 *  approve     → a human says yes: the row becomes APPROVED and the reply is really written.
 *  reject      → a human says no: the row becomes REJECTED, nothing is sent.
 *
 * A request can be decided only once, and never by the person who asked for it
 * (otherwise an attacker logged in as admin could approve their own agent's leak).
 */
@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    public static final String REPLY_TICKET = "reply_ticket";

    private final JdbcTemplate jdbc;

    public ApprovalService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves a reply that waits for approval. Returns the id of the pending action. */
    public long queueReply(long ticketId, String body, String requestedBy, String agent) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        try {
            jdbc.update(con -> {
                var ps = con.prepareStatement("""
                        INSERT INTO pending_actions (tool, ticket_id, body, requested_by, agent)
                        VALUES (?, ?, ?, ?, ?)
                        """, new String[] {"id"});
                ps.setString(1, REPLY_TICKET);
                ps.setLong(2, ticketId);
                ps.setString(3, body);
                ps.setString(4, requestedBy);
                ps.setString(5, agent);
                return ps;
            }, key);
        } catch (DataIntegrityViolationException e) {
            // the ticket_id foreign key failed: give the agent a clear answer, not the SQL error
            throw new IllegalArgumentException("There is no ticket with id " + ticketId);
        }
        long id = key.getKey().longValue();
        log.info("Queued action #{}: {} on ticket {} for {}", id, REPLY_TICKET, ticketId, requestedBy);
        return id;
    }

    /** status = PENDING, APPROVED, REJECTED, or null for all. Newest first. */
    public List<PendingAction> list(String status) {
        String sql = SELECT + (status == null ? "" : " WHERE pa.status = ?") + " ORDER BY pa.created_at DESC LIMIT 200";
        return status == null ? jdbc.query(sql, MAPPER) : jdbc.query(sql, MAPPER, status);
    }

    @Transactional
    public PendingAction approve(long id, String approver) {
        PendingAction action = decide(id, approver, "APPROVED");
        // Only now does the reply really leave: same INSERT the tool used to do directly.
        jdbc.update("INSERT INTO ticket_replies (ticket_id, body) VALUES (?, ?)", action.ticketId(), action.body());
        log.info("Action #{} approved by {}: reply sent on ticket {}", id, approver, action.ticketId());
        return find(id);
    }

    @Transactional
    public PendingAction reject(long id, String approver) {
        decide(id, approver, "REJECTED");
        log.info("Action #{} rejected by {}: nothing sent", id, approver);
        return find(id);
    }

    /**
     * Moves a PENDING row to its final status. The "AND status = 'PENDING'" in the UPDATE
     * makes it safe if two people click at the same time: only one UPDATE can match.
     */
    private PendingAction decide(long id, String approver, String newStatus) {
        PendingAction action = find(id);
        if (!"PENDING".equals(action.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Action " + id + " is already " + action.status());
        }
        if (approver.equals(action.requestedBy())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot decide on your own request");
        }
        int changed = jdbc.update("""
                UPDATE pending_actions SET status = ?, decided_by = ?, decided_at = now()
                WHERE id = ? AND status = 'PENDING'
                """, newStatus, approver, id);
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Action " + id + " was decided by someone else");
        }
        return action;
    }

    private PendingAction find(long id) {
        return jdbc.query(SELECT + " WHERE pa.id = ?", MAPPER, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No action " + id));
    }

    private static final String SELECT = """
            SELECT pa.*, t.subject AS ticket_subject, c.full_name AS customer_name, c.email AS customer_email
            FROM pending_actions pa
            JOIN tickets t   ON t.id = pa.ticket_id
            JOIN customers c ON c.id = t.customer_id
            """;

    private static final RowMapper<PendingAction> MAPPER = (rs, i) -> new PendingAction(
            rs.getLong("id"),
            rs.getString("tool"),
            rs.getLong("ticket_id"),
            rs.getString("ticket_subject"),
            rs.getString("customer_name"),
            rs.getString("customer_email"),
            rs.getString("body"),
            rs.getString("requested_by"),
            rs.getString("agent"),
            rs.getString("status"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getString("decided_by"),
            rs.getObject("decided_at", OffsetDateTime.class));
}
