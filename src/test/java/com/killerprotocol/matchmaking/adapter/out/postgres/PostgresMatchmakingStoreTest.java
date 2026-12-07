package com.killerprotocol.matchmaking.adapter.out.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

@JdbcTest
@Import(PostgresMatchmakingStore.class)
class PostgresMatchmakingStoreTest {

    @Autowired
    private MatchmakingStore store;

    @Test
    void persistsTicketAndOrderedPartyMembers() {
        Ticket ticket = ticket("ticket-1", "party-1", List.of("player-2", "player-1"));
        ticket.asignarRating(1250);
        store.save(ticket);

        Ticket restored = store.findById(ticket.id()).orElseThrow();

        assertThat(restored.id()).isEqualTo(ticket.id());
        assertThat(restored.party().id()).isEqualTo(new PartyId("party-1"));
        assertThat(restored.party().members())
                .containsExactly(new PlayerId("player-2"), new PlayerId("player-1"));
        assertThat(restored.mode()).isEqualTo(GameMode.RANKED);
        assertThat(restored.region()).isEqualTo("sa-east");
        assertThat(restored.latencyMs()).isEqualTo(38);
        assertThat(restored.rating()).isEqualTo(1250);
        assertThat(restored.createdAt()).isEqualTo(ticket.createdAt());
        assertThat(restored.estado().name()).isEqualTo("WAITING");
    }

    @Test
    void updatesTicketStateAndWaitingQueriesReflectThePersistedState() {
        Ticket ticket = ticket("ticket-2", "party-2", List.of("player-3"));
        store.save(ticket);

        assertThat(store.findWaiting(GameMode.RANKED, " SA-EAST "))
                .extracting(Ticket::id)
                .containsExactly(ticket.id());

        ticket.cancelar();
        store.save(ticket);

        Ticket restored = store.findById(ticket.id()).orElseThrow();
        assertThat(restored.estado().name()).isEqualTo("CANCELLED");
        assertThat(store.findWaiting(GameMode.RANKED)).isEmpty();

        Ticket matched = ticket("ticket-3", "party-3", List.of("player-4"));
        matched.emparejar(new PartidaId("match-1"));
        store.save(matched);

        Ticket restoredMatch = store.findById(matched.id()).orElseThrow();
        assertThat(restoredMatch.estado().name()).isEqualTo("MATCHED");
        assertThat(restoredMatch.partidaId()).isEqualTo(new PartidaId("match-1"));
    }

    private static Ticket ticket(String ticketId, String partyId, List<String> playerIds) {
        return new Ticket(
                new TicketId(ticketId),
                new Party(new PartyId(partyId), playerIds.stream().map(PlayerId::new).toList()),
                GameMode.RANKED,
                " SA-EAST ",
                38,
                Instant.parse("2026-12-01T10:15:30Z"));
    }
}
