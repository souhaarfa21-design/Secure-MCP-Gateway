package com.gatewayapp.demo.guard;

import com.gatewayapp.demo.audit.Control;

/**
 * A tool call refused by a data-security control. The audit log records it as BLOCKED,
 * with the control that refused it (SQL_GUARD by default, DB_PERMISSIONS when Postgres
 * itself said no to the read-only login).
 */
public class BlockedQueryException extends RuntimeException {

    private final String control;

    public BlockedQueryException(String reason) {
        this(Control.SQL_GUARD, reason);
    }

    public BlockedQueryException(String control, String reason) {
        super(reason);
        this.control = control;
    }

    public String control() {
        return control;
    }
}
