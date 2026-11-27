package com.killerprotocol.matchmaking.application.port.in;

import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.util.List;

public interface GetTicketUseCase {
    Ticket get(TicketId id);
    List<Ticket> list();
}
