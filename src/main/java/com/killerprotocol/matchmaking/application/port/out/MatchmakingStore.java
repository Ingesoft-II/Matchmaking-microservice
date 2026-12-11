package com.killerprotocol.matchmaking.application.port.out;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.util.List;
import java.util.Optional;

public interface MatchmakingStore {

    void save(Ticket ticket);

    List<Ticket> findWaiting(GameMode mode);

    List<Ticket> findWaiting(GameMode mode, String region);

    Optional<Ticket> findById(TicketId id);

    List<Ticket> findAll();

    void saveMatch(Partida partida);

    Optional<Partida> findActiveMatch(PlayerId playerId);

    Optional<Ticket> findActiveTicketOf(PlayerId playerId);

    boolean commitMatch(Partida partida, List<Ticket> tickets);

    void releasePartida(PartidaId partidaId, List<PlayerId> jugadores);
}
