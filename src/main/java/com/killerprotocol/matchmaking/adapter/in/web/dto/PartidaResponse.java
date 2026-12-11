package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.List;

public record PartidaResponse(String partidaId, GameMode mode, String map, String region,
                              ServerResponse server,
                              List<PlayerRatingResponse> teamA, List<PlayerRatingResponse> teamB) {


                                public static PartidaResponse from(Partida partida) {
        return new PartidaResponse(
                partida.id() == null ? null : partida.id().value(),
                partida.mode(),
                partida.map(),
                partida.region(),
                fromServerAddress(partida.serverAddress()),
                players(partida.teamA().players()),
                players(partida.teamB().players()));
    }

    private static ServerResponse fromServerAddress(String serverAddress) {
        if (serverAddress == null || serverAddress.isBlank()) {
            return null;
        }

        return new ServerResponse(serverAddress, 0, null);
    }

    private static List<PlayerRatingResponse> players(List<PlayerId> ids) {
        return ids.stream()
                .map(id -> new PlayerRatingResponse(id.value(), null))
                .toList();
    }
}