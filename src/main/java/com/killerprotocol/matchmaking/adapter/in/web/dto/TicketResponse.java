package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.time.Instant;

public record TicketResponse(String ticketId, String state, GameMode mode, String region,
                             Instant createdAt, String partidaId, ServerResponse server) {

    public static TicketResponse from(Ticket ticket) {
        TicketId id = ticket.id();
        return new TicketResponse(
                id == null ? null : id.value(),
                ticket.estado() == null ? null : ticket.estado().name(),
                ticket.mode(),
                ticket.region(),
                ticket.createdAt(),
                ticket.partidaId() == null ? null : ticket.partidaId().value(),
                null);
    }

    public static TicketResponse waiting(Ticket ticket) {
        return from(ticket);
    }

    public static TicketResponse matched(Ticket ticket, ServerResponse server) {
        TicketId id = ticket.id();
        return new TicketResponse(
                id == null ? null : id.value(),
                ticket.estado() == null ? null : ticket.estado().name(),
                ticket.mode(),
                ticket.region(),
                ticket.createdAt(),
                ticket.partidaId() == null ? null : ticket.partidaId().value(),
                server);
    }
}