package com.killerprotocol.matchmaking.application.port.in;

import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.List;

public interface FinishPartidaUseCase {

    void onPartidaFinalizada(PartidaId partidaId, List<PlayerId> jugadores);
}