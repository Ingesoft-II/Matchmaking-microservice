package com.killerprotocol.matchmaking.application.port.in;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;

public interface FindMatchUseCase {

    Ticket findMatch(PlayerId solicitante, Party party, GameMode modo, String region, int latencyMs);
}
