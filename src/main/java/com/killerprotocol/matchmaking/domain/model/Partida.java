package com.killerprotocol.matchmaking.domain.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public record Partida(PartidaId id, GameMode modo, String mapa, String region,
                      List<Jugador> equipoA, List<Jugador> equipoB,
                      int tickRate, int duracionEstimadaSeg, ReglasAntiCheat reglasAntiCheat,
                      ServerInfo servidor, Instant creadaEn) {

    public static final int TAMANO_EQUIPO = 5;
    public static final int TAMANO_PARTIDA = 10;

    public Partida {
        if (id == null || modo == null || creadaEn == null) {
            throw new IllegalArgumentException("La partida requiere id, modo e instante de creación.");
        }
        if (mapa == null || mapa.isBlank() || region == null || region.isBlank()) {
            throw new IllegalArgumentException("La partida requiere mapa y región.");
        }
        if (equipoA == null || equipoB == null) {
            throw new IllegalArgumentException("La partida requiere dos equipos.");
        }
        if (equipoA.size() != TAMANO_EQUIPO || equipoB.size() != TAMANO_EQUIPO) {
            throw new IllegalArgumentException("Cada equipo debe tener exactamente " + TAMANO_EQUIPO + " jugadores.");
        }
        if (servidor == null) {
            throw new IllegalArgumentException("La partida requiere un servidor asignado.");
        }
        if (reglasAntiCheat == null) {
            throw new IllegalArgumentException("La partida requiere reglas de anti-cheat.");
        }
        if (tickRate <= 120) {
            throw new IllegalArgumentException("El tick rate debe superar los 120 Hz (RNF_01).");
        }
        if (duracionEstimadaSeg <= 0) {
            throw new IllegalArgumentException("La duración estimada debe ser positiva.");
        }
        Set<PlayerId> todos = new HashSet<>();
        Stream.concat(equipoA.stream(), equipoB.stream())
                .map(Jugador::id)
                .forEach(todos::add);
        if (todos.size() != TAMANO_PARTIDA) {
            throw new IllegalArgumentException("La partida debe tener exactamente " + TAMANO_PARTIDA
                    + " jugadores distintos.");
        }
        equipoA = List.copyOf(equipoA);
        equipoB = List.copyOf(equipoB);
    }

    public List<PlayerId> jugadoresA() {
        return equipoA.stream().map(Jugador::id).toList();
    }

    public List<PlayerId> jugadoresB() {
        return equipoB.stream().map(Jugador::id).toList();
    }

    public List<PlayerId> todosLosJugadores() {
        List<PlayerId> todos = new java.util.ArrayList<>(jugadoresA());
        todos.addAll(jugadoresB());
        return List.copyOf(todos);
    }
}
