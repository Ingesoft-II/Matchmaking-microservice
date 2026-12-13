package com.killerprotocol.matchmaking.domain.exception;

public class NoServerAvailableException extends RuntimeException {

    private final String region;

    public NoServerAvailableException(String region) {
        super("No hay servidores disponibles para la región " + region + ".");
        this.region = region;
    }

    public String region() {
        return region;
    }
}