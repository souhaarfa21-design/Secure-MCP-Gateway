-- V5: the approval queue (week 2 Thu–Fri, Person B).
-- reply_ticket no longer sends anything: it writes a PENDING row here.
-- A human (ADMIN) approves it (→ the reply is really written to ticket_replies)
-- or rejects it (→ nothing is sent). This stops the "exfiltration" leg of the attack:
-- an injected ticket can make the agent WRITE a leaking reply, but nobody receives it
-- unless a human reads it and clicks Approve.
--
-- Numbered V5 (not V3) because souha's branch already uses V3 and V4 (read-only role,
-- row-level security). spring.flyway.out-of-order=true lets those still run later.

CREATE TABLE pending_actions (
                                 id            BIGSERIAL PRIMARY KEY,
                                 tool          VARCHAR(80)  NOT NULL,                 -- which tool asked for it (reply_ticket)
                                 ticket_id     BIGINT       NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
                                 body          TEXT         NOT NULL,                 -- the reply text the customer would get
                                 requested_by  VARCHAR(60)  NOT NULL,                 -- the user the agent was acting for
                                 agent         VARCHAR(60),
                                 status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
                                     CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
                                 created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                 decided_by    VARCHAR(60),                           -- the human who approved / rejected
                                 decided_at    TIMESTAMPTZ
);

CREATE INDEX idx_pending_status ON pending_actions (status, created_at);