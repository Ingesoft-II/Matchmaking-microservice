package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FinishPartidaService implements FinishPartidaUseCase {

    private static final Logger log = LoggerFactory.getLogger(FinishPartidaService.class);

    private final MatchmakingStore store;

    public FinishPartidaService(MatchmakingStore store) {
        this.store = store;
    }

    @Override
    public void onPartidaFinalizada(PartidaId partidaId, List<PlayerId> jugadores) {
        validar(partidaId, jugadores);

        log.info("Cierre de partida {}: liberando {} jugadores.", partidaId.value(), jugadores.size());
        store.releasePartida(partidaId, jugadores);
    }

    private void validar(PartidaId partidaId, List<PlayerId> jugadores) {
        if (partidaId == null) {
            throw new IllegalArgumentException("La partida finalizada requiere un identificador.");
        }
        if (jugadores == null || jugadores.isEmpty()) {
            throw new IllegalArgumentException("La partida finalizada requiere al menos un jugador.");
        }
    }
}
