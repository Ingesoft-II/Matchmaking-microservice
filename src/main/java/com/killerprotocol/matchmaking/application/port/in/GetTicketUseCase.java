package com.killerprotocol.matchmaking.application.port.in;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.time.Instant;

public interface GetTicketUseCase {

    TicketView get(TicketId id, PlayerId solicitante);

    record TicketView(String ticketId, String estado, GameMode mode, String region, Instant createdAt,
                      String partidaId, ServerInfo servidor) {
    }
}
