package com.killerprotocol.matchmaking.domain.model;

public record Jugador(PlayerId id, Integer rating) {

    public Jugador {
        if (id == null) {
            throw new IllegalArgumentException("El jugador requiere un identificador.");
        }
    }
}