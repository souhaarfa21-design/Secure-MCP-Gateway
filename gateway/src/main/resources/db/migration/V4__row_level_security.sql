-- V4: row-level security (week 2, Person A — rebuilt on this branch from souha's V4).
--
-- Each support user only sees the customers they manage (customers.account_manager,
-- filled by the seeder with alice / bob / carol). An ADMIN sees everything.
--
-- Who is "the current user"? The gateway runs, inside the SAME transaction as the query:
--     SELECT set_config('app.user', 'alice', true), set_config('app.role', 'SUPPORT', true)
-- "true" = local to this transaction. That matters because connections are pooled and
-- reused: a value set for alice must never still be there when bob's query uses the
-- same connection a second later.
--
-- The policies only apply to gateway_readonly. The main "gateway" login owns the tables
-- (and is a superuser in Docker), so the audit log, approvals and seeder are not affected.

ALTER TABLE customers      ENABLE ROW LEVEL SECURITY;
ALTER TABLE tickets        ENABLE ROW LEVEL SECURITY;
ALTER TABLE ticket_replies ENABLE ROW LEVEL SECURITY;

CREATE POLICY customers_by_manager ON customers
    FOR SELECT TO gateway_readonly
    USING (current_setting('app.role', true) = 'ADMIN'
           OR account_manager = current_setting('app.user', true));

-- A ticket is visible when its customer is visible. The sub-SELECT on customers is itself
-- filtered by the policy above, so this follows the same rule automatically.
CREATE POLICY tickets_by_manager ON tickets
    FOR SELECT TO gateway_readonly
    USING (customer_id IN (SELECT id FROM customers));

CREATE POLICY replies_by_manager ON ticket_replies
    FOR SELECT TO gateway_readonly
    USING (ticket_id IN (SELECT id FROM tickets));
