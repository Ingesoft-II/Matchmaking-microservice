package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;

public class CancelService implements CancelUseCase {
    private final MatchmakingStore store;

    public CancelService(MatchmakingStore store) {
        this.store = store;
    }

    @Override
    public Ticket cancel(TicketId id) {
        Ticket ticket = store.findById(id)
                .orElseThrow(() -> new TicketNoEncontradoException(id == null ? "null" : id.value()));
        ticket.cancelar();
        store.save(ticket);
        return ticket;
    }
}
