-- V8: the support team is now teyssir, souha and amin (they were alice, bob and carol).
--
-- Row-level security (V4) shows a support user the customers whose account_manager equals
-- their login name, so the stored names must follow the new logins.
-- On a fresh database this changes nothing: Flyway runs before the seeder, which already
-- writes the new names. The audit log, approvals and alerts keep the old names on purpose:
-- they are a record of what happened and must not be rewritten.

UPDATE customers
SET account_manager = CASE account_manager
                          WHEN 'alice' THEN 'teyssir'
                          WHEN 'bob'   THEN 'souha'
                          WHEN 'carol' THEN 'amin'
                      END
WHERE account_manager IN ('alice', 'bob', 'carol');
