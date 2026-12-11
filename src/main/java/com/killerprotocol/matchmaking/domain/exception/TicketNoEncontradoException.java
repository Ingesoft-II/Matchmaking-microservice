package com.killerprotocol.matchmaking.domain.exception;

public class TicketNoEncontradoException extends RuntimeException {

    private final String ticketId;

    public TicketNoEncontradoException(String ticketId) {
        super("No existe el ticket " + ticketId);
        this.ticketId = ticketId;
    }

    public String ticketId() {
        return ticketId;
    }
}