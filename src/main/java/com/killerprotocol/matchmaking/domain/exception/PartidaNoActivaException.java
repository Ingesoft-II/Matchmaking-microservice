package com.killerprotocol.matchmaking.domain.exception;

public class PartidaNoActivaException extends RuntimeException {

    private final String playerId;

    public PartidaNoActivaException(String playerId) {
        super("No hay partida activa para el jugador " + playerId);
        this.playerId = playerId;
    }

    public String playerId() {
        return playerId;
    }
}