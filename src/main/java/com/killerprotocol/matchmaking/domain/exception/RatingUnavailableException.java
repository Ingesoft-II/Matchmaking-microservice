package com.killerprotocol.matchmaking.domain.exception;

public class RatingUnavailableException extends RuntimeException {

    private final String playerId;

    public RatingUnavailableException(String playerId, String reason) {
        super("Rating no disponible para el jugador " + playerId + ": " + reason);
        this.playerId = playerId;
    }

    public RatingUnavailableException(String playerId, String reason, Throwable cause) {
        super("Rating no disponible para el jugador " + playerId + ": " + reason, cause);
        this.playerId = playerId;
    }

    public String playerId() {
        return playerId;
    }
}