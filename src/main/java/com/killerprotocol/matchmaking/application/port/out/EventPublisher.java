package com.killerprotocol.matchmaking.application.port.out;

import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.Ticket;

public interface EventPublisher {

    void partidaCreada(Partida partida);

    void ticketCancelado(Ticket ticket);

    void ticketExpirado(Ticket ticket);
}
