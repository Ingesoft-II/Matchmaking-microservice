package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.time.Instant;
import java.util.List;

public record PartidaCreadaResponse(String partidaId, GameMode mode, String map, String region,
                                    String serverAddress,
                                    List<String> teamA, List<String> teamB, Instant createdAt) {

    public static PartidaCreadaResponse from(Partida partida) {
        return new PartidaCreadaResponse(
                partida.id() == null ? null : partida.id().value(),
                partida.mode(),
                partida.map(),
                partida.region(),
                partida.serverAddress(),
                players(partida.teamA().players()),
                players(partida.teamB().players()),
                partida.createdAt());
    }

    private static List<String> players(List<PlayerId> ids) {
        return ids.stream().map(PlayerId::value).toList();
    }
}