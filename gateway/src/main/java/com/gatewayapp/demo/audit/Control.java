package com.gatewayapp.demo.audit;

/**
 * Names of the defences, written in audit_log.control and shown on the dashboard
 * ("blocks by control"). Plain strings, so they read well in SQL.
 */
public final class Control {

    public static final String POLICY = "POLICY";                    // role → allowed tools (Person B)
    public static final String VALIDATION = "VALIDATION";            // Bean Validation on tool inputs (both)
    public static final String SQL_GUARD = "SQL_GUARD";              // JSqlParser checks (Person A)
    public static final String DB_PERMISSIONS = "DB_PERMISSIONS";    // read-only login + row-level security (Person A)
    public static final String INJECTION_FILTER = "INJECTION_FILTER";// Prompt Guard + rules + fencing (Person B)
    public static final String LEAK_DETECTOR = "LEAK_DETECTOR";      // 3-sigma rule on result sizes (Person A)
    public static final String APPROVAL = "APPROVAL";                // writes wait for a human (Person B)

    private Control() {
    }
}
