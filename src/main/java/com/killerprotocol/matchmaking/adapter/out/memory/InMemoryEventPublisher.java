package com.killerprotocol.matchmaking.adapter.out.memory;

import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;

@Component
public class InMemoryEventPublisher implements EventPublisher {

    private final List<Partida> partidasCreadas = new CopyOnWriteArrayList<>();
    private final List<Ticket> ticketsCancelados = new CopyOnWriteArrayList<>();
    private final List<Ticket> ticketsExpirados = new CopyOnWriteArrayList<>();

    @Override
    public void partidaCreada(Partida partida) {
        partidasCreadas.add(partida);
    }

    @Override
    public void ticketCancelado(Ticket ticket) {
        ticketsCancelados.add(ticket);
    }

    @Override
    public void ticketExpirado(Ticket ticket) {
        ticketsExpirados.add(ticket);
    }

    public List<Partida> publicadas() {
        return List.copyOf(partidasCreadas);
    }

    public List<Ticket> cancelados() {
        return List.copyOf(ticketsCancelados);
    }

    public List<Ticket> expirados() {
        return List.copyOf(ticketsExpirados);
    }
}
