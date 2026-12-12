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
import java.util.Comparator;
import java.util.List;

public final class PartidaClasificatoriaBuilder implements PartidaBuilder {

    private static final int TICK_RATE = 128;
    private static final int DURACION_ESTIMADA_SEG = 2400;

    private PartidaId id;
    private String map;
    private String region;
    private ServerInfo server;
    private List<Jugador> jugadores;
    private Team teamA;
    private Team teamB;
    private int tickRate = TICK_RATE;
    private int duracionEstimadaSeg = DURACION_ESTIMADA_SEG;
    private ReglasAntiCheat reglasAntiCheat = new ReglasAntiCheat(true);
    private Instant createdAt;

    @Override public PartidaBuilder id(PartidaId value) { id = value; return this; }
    @Override public PartidaBuilder mode(GameMode value) {
        if (value != GameMode.RANKED) {
            throw new IllegalArgumentException("El builder ranked requiere modo RANKED.");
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
                    "La partida clasificatoria requiere id, mapa, región, servidor e instante de creación.");
        }
        if (jugadores == null || jugadores.size() != Partida.TAMANO_PARTIDA) {
            throw new PartidaInvalidaException(
                    "La partida clasificatoria requiere exactamente " + Partida.TAMANO_PARTIDA + " jugadores.");
        }
        if (jugadores.stream().anyMatch(j -> j.rating() == null)) {
            throw new PartidaInvalidaException(
                    "Todos los jugadores de una partida clasificatoria deben tener rating.");
        }
        if (teamA == null || teamB == null) {
            repartirEnSerpiente();
        }
        return new Partida(id, GameMode.RANKED, map, region, equipoA(), equipoB(),
                tickRate, duracionEstimadaSeg, reglasAntiCheat, server, createdAt);
    }

    /** Reparto en serpiente: A, B, B, A, A, B, B, A, A, B sobre ratings descendentes. */
    private void repartirEnSerpiente() {
        List<Jugador> ordenados = jugadores.stream()
                .sorted(Comparator.comparingInt(Jugador::rating).reversed())
                .toList();
        List<Jugador> a = new ArrayList<>();
        List<Jugador> b = new ArrayList<>();
        int[] patron = {0, 1, 1, 0, 0, 1, 1, 0, 0, 1}; // A B B A A B B A A B
        for (int i = 0; i < ordenados.size(); i++) {
            if (patron[i] == 0) {
                a.add(ordenados.get(i));
            } else {
                b.add(ordenados.get(i));
            }
        }
        teamA = new Team(a.stream().map(Jugador::id).toList());
        teamB = new Team(b.stream().map(Jugador::id).toList());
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
