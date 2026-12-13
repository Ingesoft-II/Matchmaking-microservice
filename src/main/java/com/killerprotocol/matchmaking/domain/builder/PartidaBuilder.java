package com.killerprotocol.matchmaking.domain.builder;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Team;
import java.time.Instant;
import java.util.List;

public interface PartidaBuilder {

    PartidaBuilder id(PartidaId id);

    PartidaBuilder mode(GameMode mode);

    PartidaBuilder map(String map);

    PartidaBuilder region(String region);

    PartidaBuilder server(ServerInfo server);

    PartidaBuilder jugadores(List<Jugador> jugadores);

    PartidaBuilder teams(Team teamA, Team teamB);

    PartidaBuilder tickRate(int tickRate);

    PartidaBuilder duracionEstimadaSeg(int duracionEstimadaSeg);

    PartidaBuilder reglasAntiCheat(ReglasAntiCheat reglasAntiCheat);

    PartidaBuilder createdAt(Instant createdAt);

    Partida build();
}
