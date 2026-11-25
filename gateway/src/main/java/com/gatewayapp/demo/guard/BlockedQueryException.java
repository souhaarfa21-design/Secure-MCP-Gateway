package com.gatewayapp.demo.guard;

public class BlockedQueryException extends RuntimeException {
    public BlockedQueryException(String reason) {
        super(reason);
    }
}