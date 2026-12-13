package com.killerprotocol.matchmaking.domain.exception;

public class JugadorOcupadoException extends RuntimeException {

    private final String playerId;

    public JugadorOcupadoException(String playerId) {
        super("El jugador " + playerId + " ya está en cola o en una partida activa.");
        this.playerId = playerId;
    }

    public String playerId() {
        return playerId;
    }
}