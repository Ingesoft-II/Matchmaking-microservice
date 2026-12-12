package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase.TicketView;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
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

    public static TicketResponse from(TicketView view) {
        return new TicketResponse(
                view.ticketId(),
                view.estado(),
                view.mode(),
                view.region(),
                view.createdAt(),
                view.partidaId(),
                fromServer(view.servidor()));
    }

    private static ServerResponse fromServer(ServerInfo server) {
        if (server == null) {
            return null;
        }
        return new ServerResponse(server.host(), server.port(), server.token());
    }
}