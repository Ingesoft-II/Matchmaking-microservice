package com.killerprotocol.matchmaking.adapter.out.memory;

import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.StoreHealth;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!compose")
public class InMemoryMatchmakingStore implements MatchmakingStore, StoreHealth {

    private final ConcurrentMap<TicketId, Ticket> tickets = new ConcurrentHashMap<>();
    private final ConcurrentMap<PartidaId, Partida> matches = new ConcurrentHashMap<>();
    private final ReentrantLock commitLock = new ReentrantLock();

    @Override
    public void save(Ticket ticket) {
        tickets.put(ticket.id(), ticket.versionIncrementada());
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode) {
        return findWaiting(mode, null);
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode, String region) {
        String normalizedRegion = region == null ? null : region.trim().toLowerCase(Locale.ROOT);
        return tickets.values().stream()
                .filter(t -> t.mode() == mode
                        && (normalizedRegion == null || t.region().equals(normalizedRegion))
                        && t.estado().name().equals("WAITING"))
                .sorted(Comparator.comparing(Ticket::createdAt).thenComparing(t -> t.id().value()))
                .toList();
    }

    @Override
    public Optional<Ticket> findById(TicketId id) {
        return Optional.ofNullable(tickets.get(id));
    }

    @Override
    public List<Ticket> findAll() {
        return tickets.values().stream()
                .sorted(Comparator.comparing(Ticket::createdAt).reversed())
                .toList();
    }

    @Override
    public void saveMatch(Partida partida) {
        matches.put(partida.id(), partida);
    }

    @Override
    public Optional<Partida> findActiveMatch(PlayerId playerId) {
        return matches.values().stream()
                .filter(p -> p.jugadoresA().contains(playerId) || p.jugadoresB().contains(playerId))
                .findFirst();
    }

    @Override
    public Optional<Ticket> findActiveTicketOf(PlayerId playerId) {
        return tickets.values().stream()
                .filter(t -> t.party().members().contains(playerId))
                .filter(t -> t.estado().name().equals("WAITING") || t.estado().name().equals("MATCHED"))
                .findFirst();
    }

    @Override
    public boolean commitMatch(Partida partida, List<Ticket> ticketsDelGrupo) {
        commitLock.lock();
        try {

            for (Ticket ticket : ticketsDelGrupo) {
                Ticket actual = tickets.get(ticket.id());
                if (actual == null || !actual.estado().name().equals("WAITING")) {
                    return false;
                }
            }

            for (Ticket ticket : ticketsDelGrupo) {
                Ticket actual = tickets.get(ticket.id());
                actual.emparejar(partida.id());
                tickets.put(ticket.id(), actual.versionIncrementada());
            }
            matches.put(partida.id(), partida);
            return true;
        } finally {
            commitLock.unlock();
        }
    }

    @Override
    public void releasePartida(PartidaId partidaId, List<PlayerId> jugadores) {
        if (partidaId == null) {
            return;
        }
        commitLock.lock();
        try {
            matches.remove(partidaId);
            if (jugadores == null || jugadores.isEmpty()) {
                return;
            }
            Set<PlayerId> aLiberar = Set.copyOf(jugadores);
            tickets.entrySet().removeIf(entry -> perteneceAPartidaLiberada(entry.getValue(), partidaId, aLiberar));
        } finally {
            commitLock.unlock();
        }
    }

    private boolean perteneceAPartidaLiberada(Ticket ticket, PartidaId partidaId, Set<PlayerId> aLiberar) {
        boolean referenciaLaPartida = ticket.partidaId() != null
                && ticket.partidaId().equals(partidaId);
        if (!referenciaLaPartida) {
            return false;
        }
        return ticket.party().members().stream().anyMatch(aLiberar::contains);
    }

    @Override
    public boolean disponible() {
        return true;
    }
}
