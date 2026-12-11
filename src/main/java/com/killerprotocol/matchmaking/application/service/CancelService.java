package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;

public class CancelService implements CancelUseCase {

    private final MatchmakingStore store;
    private final EventPublisher events;

    public CancelService(MatchmakingStore store) {
        this(store, null);
    }

    public CancelService(MatchmakingStore store, EventPublisher events) {
        this.store = store;
        this.events = events;
    }

    @Override
    public Ticket cancel(TicketId id, PlayerId solicitante) {
        Ticket ticket = store.findById(id)
                .orElseThrow(() -> new TicketNoEncontradoException(id == null ? "null" : id.value()));
        if (solicitante != null && !ticket.party().members().contains(solicitante)) {
            throw new AccesoDenegadoException(
                    "El jugador " + solicitante.value() + " no pertenece al ticket " + id.value() + ".");
        }
        ticket.cancelar();
        store.save(ticket);
        if (events != null) {
            events.ticketCancelado(ticket);
        }
        return ticket;
    }
}
