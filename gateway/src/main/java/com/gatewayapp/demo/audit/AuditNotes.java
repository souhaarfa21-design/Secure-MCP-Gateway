package com.gatewayapp.demo.audit;

import java.util.ArrayList;
import java.util.List;

/**
 * A small notepad for the CURRENT tool call, so code deep inside a tool can tell the
 * audit log "something happened" without throwing an exception.
 *
 * Example: the injection filter removed a ticket text from the result. The call still
 * succeeds (the agent gets the other rows), but the audit row should say FLAGGED,
 * control = INJECTION_FILTER, and why.
 *
 * It lives in a ThreadLocal: one notepad per request thread. The AuditAspect opens it
 * before the tool runs and always clears it afterwards (pooled threads are reused).
 */
public final class AuditNotes {

    private static final ThreadLocal<AuditNotes> CURRENT = new ThreadLocal<>();

    private String control;
    private boolean flagged;
    private final List<String> messages = new ArrayList<>();

    static AuditNotes open() {
        AuditNotes notes = new AuditNotes();
        CURRENT.set(notes);
        return notes;
    }

    static void close() {
        CURRENT.remove();
    }

    /** Something suspicious was found and handled (the call itself still went through). */
    public static void flag(String control, String message) {
        AuditNotes notes = CURRENT.get();
        if (notes != null) {
            notes.flagged = true;
            notes.control = control;
            notes.messages.add(message);
        }
    }

    /** Just a remark, e.g. "reply queued for approval as action #12". */
    public static void note(String control, String message) {
        AuditNotes notes = CURRENT.get();
        if (notes != null) {
            if (notes.control == null) {
                notes.control = control;
            }
            notes.messages.add(message);
        }
    }

    boolean flagged() {
        return flagged;
    }

    String control() {
        return control;
    }

    String text() {
        return messages.isEmpty() ? null : String.join("; ", messages);
    }
}
