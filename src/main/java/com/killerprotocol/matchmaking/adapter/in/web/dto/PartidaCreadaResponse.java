package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import java.time.Instant;
import java.util.List;

public record PartidaCreadaResponse(String partidaId, GameMode mode, String map, String region,
                                    String serverAddress,
                                    List<String> teamA, List<String> teamB, Instant createdAt) {

    public static PartidaCreadaResponse from(Partida partida) {
        return new PartidaCreadaResponse(
                partida.id() == null ? null : partida.id().value(),
                partida.modo(),
                partida.mapa(),
                partida.region(),
                partida.servidor() == null ? null : partida.servidor().host(),
                players(partida.jugadoresA()),
                players(partida.jugadoresB()),
                partida.creadaEn());
    }

    private static List<String> players(List<com.killerprotocol.matchmaking.domain.model.PlayerId> ids) {
        return ids.stream()
                .map(com.killerprotocol.matchmaking.domain.model.PlayerId::value)
                .toList();
    }
}