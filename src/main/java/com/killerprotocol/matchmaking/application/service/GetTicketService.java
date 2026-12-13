package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.util.Optional;

public class GetTicketService implements GetTicketUseCase {

    private final MatchmakingStore store;

    public GetTicketService(MatchmakingStore store) {
        this.store = store;
    }

    @Override
    public TicketView get(TicketId id, PlayerId solicitante) {
        Ticket ticket = store.findById(id)
                .orElseThrow(() -> new TicketNoEncontradoException(id == null ? "null" : id.value()));
        if (solicitante != null && !ticket.party().members().contains(solicitante)) {
            throw new AccesoDenegadoException(
                    "El jugador " + solicitante.value() + " no pertenece al ticket " + id.value() + ".");
        }
        return vista(ticket);
    }

    private TicketView vista(Ticket ticket) {
        String partidaId = ticket.partidaId() == null ? null : ticket.partidaId().value();
        ServerInfo servidor = null;
        if (ticket.partidaId() != null) {
            Optional<Partida> partida = ticket.party().members().stream()
                    .map(store::findActiveMatch)
                    .filter(Optional::isPresent)
                    .map(Optional::orElseThrow)
                    .filter(p -> p.id().equals(ticket.partidaId()))
                    .findFirst();
            servidor = partida.map(Partida::servidor).orElse(null);
        }
        return new TicketView(
                ticket.id() == null ? null : ticket.id().value(),
                ticket.estado() == null ? null : ticket.estado().name(),
                ticket.mode(),
                ticket.region(),
                ticket.createdAt(),
                partidaId,
                servidor);
    }
}
