package com.killerprotocol.matchmaking.domain.builder;

import com.killerprotocol.matchmaking.domain.exception.PartidaInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Team;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class PartidaArcadeBuilder implements PartidaBuilder {

    private static final int TICK_RATE = 128;
    private static final int DURACION_ESTIMADA_SEG = 900;

    private PartidaId id;
    private String map;
    private String region;
    private ServerInfo server;
    private List<Jugador> jugadores;
    private Team teamA;
    private Team teamB;
    private int tickRate = TICK_RATE;
    private int duracionEstimadaSeg = DURACION_ESTIMADA_SEG;
    private ReglasAntiCheat reglasAntiCheat = new ReglasAntiCheat(false);
    private Instant createdAt;

    @Override public PartidaBuilder id(PartidaId value) { id = value; return this; }
    @Override public PartidaBuilder mode(GameMode value) {
        if (value != GameMode.ARCADE) {
            throw new IllegalArgumentException("Se requiere modo ARCADE.");
        }
        return this;
    }
    @Override public PartidaBuilder map(String value) { map = value; return this; }
    @Override public PartidaBuilder region(String value) { region = value; return this; }
    @Override public PartidaBuilder server(ServerInfo value) { server = value; return this; }
    @Override public PartidaBuilder jugadores(List<Jugador> value) { jugadores = value; return this; }
    @Override public PartidaBuilder teams(Team a, Team b) { teamA = a; teamB = b; return this; }
    @Override public PartidaBuilder tickRate(int value) { tickRate = value; return this; }
    @Override public PartidaBuilder duracionEstimadaSeg(int value) { duracionEstimadaSeg = value; return this; }
    @Override public PartidaBuilder reglasAntiCheat(ReglasAntiCheat value) { reglasAntiCheat = value; return this; }
    @Override public PartidaBuilder createdAt(Instant value) { createdAt = value; return this; }

    @Override
    public Partida build() {
        if (id == null || map == null || map.isBlank() || region == null || region.isBlank()
                || server == null || createdAt == null) {
            throw new PartidaInvalidaException(
                    "La partida arcade requiere id, mapa, región, servidor e instante de creación.");
        }
        if (jugadores == null || jugadores.size() != Partida.TAMANO_PARTIDA) {
            throw new PartidaInvalidaException(
                    "La partida arcade requiere exactamente " + Partida.TAMANO_PARTIDA + " jugadores.");
        }
        if (teamA == null || teamB == null) {
            repartirEnOrdenDeLlegada();
        }
        return new Partida(id, GameMode.ARCADE, map, region, equipoA(), equipoB(),
                tickRate, duracionEstimadaSeg, reglasAntiCheat, server, createdAt);
    }

    private void repartirEnOrdenDeLlegada() {
        List<Jugador> orden = List.copyOf(jugadores);
        teamA = new Team(orden.subList(0, Partida.TAMANO_EQUIPO).stream().map(Jugador::id).toList());
        teamB = new Team(orden.subList(Partida.TAMANO_EQUIPO, Partida.TAMANO_PARTIDA).stream()
                .map(Jugador::id).toList());
    }

    private List<Jugador> equipoA() {
        return equipo(teamA);
    }

    private List<Jugador> equipoB() {
        return equipo(teamB);
    }

    private List<Jugador> equipo(Team team) {
        List<Jugador> equipo = new ArrayList<>();
        for (var player : team.players()) {
            equipo.add(jugadores.stream()
                    .filter(j -> j.id().equals(player))
                    .findFirst()
                    .orElseThrow(() -> new PartidaInvalidaException(
                            "El equipo contiene un jugador que no está en el grupo.")));
        }
        return equipo;
    }
}
