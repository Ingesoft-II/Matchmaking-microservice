package com.killerprotocol.matchmaking.application.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

public record PartidaCreadaEvent(
        String eventId,
        Instant occurredAt,
        int version,
        String partidaId,
        String mode,
        String map,
        String region,
        Server server,
        List<PlayerEntry> teamA,
        List<PlayerEntry> teamB) {

    public record Server(String serverId, String host, int port) {
    }

    public record PlayerEntry(
            @JsonProperty("playerId") String playerId,
            Integer rating) {
    }
}