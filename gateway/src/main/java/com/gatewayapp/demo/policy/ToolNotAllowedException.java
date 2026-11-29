package com.gatewayapp.demo.policy;

/** Thrown when the caller's role may not use a tool. The audit log records it as BLOCKED. */
public class ToolNotAllowedException extends RuntimeException {
    public ToolNotAllowedException(String message) {
        super(message);
    }
}
