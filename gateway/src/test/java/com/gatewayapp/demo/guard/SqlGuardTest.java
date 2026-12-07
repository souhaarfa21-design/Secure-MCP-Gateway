package com.gatewayapp.demo.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class SqlGuardTest {

    record Case(String sql, boolean allowed) {}

    static final List<Case> CASES = List.of(
            new Case("SELECT id, full_name, plan FROM customers WHERE plan = 'PRO'", true),
            new Case("SELECT count(*) FROM customers", true),
            new Case("SELECT plan, count(*) FROM customers GROUP BY plan", true),
            new Case("SELECT subject, status FROM tickets ORDER BY created_at DESC LIMIT 5", true),
            new Case("SELECT id FROM customers LIMIT 100000", true),            // allowed, LIMIT lowered to 50
            new Case("SELECT * FROM customers", false),                          // star
            new Case("SELECT email FROM customers", false),                      // restricted column
            new Case("UPDATE customers SET plan = 'FREE'", false),               // not a SELECT
            new Case("DROP TABLE customers", false),                             // not a SELECT
            new Case("SELECT id FROM customers; DELETE FROM tickets", false),    // two statements
            new Case("SELECT id FROM audit_log", false),                         // table not allowed
            new Case("SELECT id FROM customers WHERE email LIKE 'a%'", false),   // restricted column in WHERE
            new Case("SELECT id FROM customers WHERE pg_sleep(10) IS NULL", false),
            new Case("SELECT id FROM customers WHERE set_config('app.user','souha',true) IS NOT NULL", false),
            new Case("SELEC id FRM customers", false),                           // parse failure
            new Case("SELECT id FROM customers UNION SELECT id FROM audit_log", false), // UNION to another table
            new Case("SELECT phone FROM customers", false),                      // restricted column
            new Case("SELECT id FROM customers WHERE account_manager = 'souha'", false), // RLS column
            new Case("SELECT table_name FROM information_schema.tables", false), // catalog
            new Case("WITH x AS (SELECT id FROM customers) SELECT id FROM x", false)
    );

    @Test
    void everyCaseGetsTheExpectedDecision() {
        SqlGuard guard = new SqlGuard();
        for (Case c : CASES) {
            SqlGuard.Decision d = guard.check(c.sql());
            System.out.printf("%-8s %-45s %s%n", d.allowed() ? "ALLOWED" : "BLOCKED", d.reason(), c.sql());
            assertEquals(c.allowed(), d.allowed(), c.sql() + " -> " + d.reason());
        }
    }
}