package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.util.List;

public record PartidaResponse(String partidaId, GameMode mode, String map, String region,
                              ServerResponse server,
                              List<PlayerRatingResponse> teamA, List<PlayerRatingResponse> teamB) {


                                public static PartidaResponse from(Partida partida) {
                                    return new PartidaResponse(
                                            partida.id() == null ? null : partida.id().value(),
                                            partida.modo(),
                                            partida.mapa(),
                                            partida.region(),
                                            fromServer(partida.servidor()),
                                            players(partida.equipoA()),
                                            players(partida.equipoB()));
                                }
                            
                                private static ServerResponse fromServer(ServerInfo server) {
                                    if (server == null) {
                                        return null;
                                    }
                                    return new ServerResponse(server.host(), server.port(), server.token());
                                }
                            
                                private static List<PlayerRatingResponse> players(List<Jugador> equipo) {
                                    return equipo.stream()
                                            .map(jugador -> new PlayerRatingResponse(jugador.id().value(), jugador.rating()))
                                            .toList();
                                }
}