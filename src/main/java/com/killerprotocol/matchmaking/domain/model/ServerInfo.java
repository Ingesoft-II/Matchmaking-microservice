package com.killerprotocol.matchmaking.domain.model;

public record ServerInfo(String serverId, String host, int port, String token) {

    public ServerInfo {
        if (serverId == null || serverId.isBlank()) {
            throw new IllegalArgumentException("El servidor requiere un identificador.");
        }
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("El servidor requiere un host.");
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("El puerto del servidor debe estar entre 1 y 65535.");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("El servidor requiere un token de conexión.");
        }
    }
}