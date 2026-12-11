package com.killerprotocol.matchmaking.application.event;

import java.time.Instant;
import java.util.List;

public record TicketCanceladoEvent(
        String eventId,
        Instant occurredAt,
        int version,
        String ticketId,
        List<String> playerIds,
        String mode,
        String region) {
}