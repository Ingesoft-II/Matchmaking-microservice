package com.killerprotocol.matchmaking.domain.exception;

public class TicketConflictException extends RuntimeException {

    public TicketConflictException(String message) {
        super(message);
    }

    public TicketConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}