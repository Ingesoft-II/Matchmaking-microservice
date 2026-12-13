package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.exception.JugadorOcupadoException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

public class FindMatchService implements FindMatchUseCase {

    private final MatchmakingStore store;
    private final RatingProvider ratings;
    private final Clock clock;

    public FindMatchService(MatchmakingStore store, RatingProvider ratings) {
        this(store, ratings, Clock.systemUTC());
    }

    public FindMatchService(MatchmakingStore store, RatingProvider ratings, Clock clock) {
        this.store = store;
        this.ratings = ratings;
        this.clock = clock;
    }

    @Override
    public Ticket findMatch(PlayerId solicitante, Party party, GameMode mode, String region, int latencyMs) {
        validar(solicitante, party, mode, region, latencyMs);
        verificarOcupacion(party);

        Ticket ticket = new Ticket(new TicketId(UUID.randomUUID().toString()), party, mode,
                region, latencyMs, clock.instant());
        store.save(ticket);
        return ticket;
    }

    private void validar(PlayerId solicitante, Party party, GameMode mode, String region, int latencyMs) {
        if (solicitante == null) {
            throw new IllegalArgumentException("El solicitante no puede ser nulo.");
        }
        if (party == null) {
            throw new IllegalArgumentException("El party no puede ser nulo.");
        }
        if (mode == null) {
            throw new IllegalArgumentException("El modo de juego no puede ser nulo.");
        }
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("La región no puede estar vacía.");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("La latencia no puede ser negativa.");
        }
        if (!party.members().contains(solicitante)) {
            throw new IllegalArgumentException(
                    "El solicitante " + solicitante.value() + " debe ser miembro del party.");
        }
    }

    private void verificarOcupacion(Party party) {
        for (PlayerId miembro : party.members()) {
            if (store.findActiveTicketOf(miembro).isPresent()
                    || store.findActiveMatch(miembro).isPresent()) {
                throw new JugadorOcupadoException(miembro.value());
            }
        }
    }
}
