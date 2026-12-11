package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.List;

public class FinishPartidaService implements FinishPartidaUseCase {

    private final MatchmakingStore store;

    public FinishPartidaService(MatchmakingStore store) {
        this.store = store;
    }

    @Override
    public void onPartidaFinalizada(PartidaId partidaId, List<PlayerId> jugadores) {
        if (partidaId == null) {
            throw new IllegalArgumentException("La partida finalizada requiere un identificador.");
        }
        if (jugadores == null || jugadores.isEmpty()) {
            throw new IllegalArgumentException("La partida finalizada requiere al menos un jugador.");
        }
        store.releasePartida(partidaId, jugadores);
    }
}