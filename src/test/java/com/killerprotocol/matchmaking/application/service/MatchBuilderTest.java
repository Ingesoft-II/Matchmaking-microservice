package com.killerprotocol.matchmaking.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.domain.model.*;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MatchBuilderTest {
    private static final Instant NOW = Instant.parse("2026-10-19T20:00:00Z");
    private final MatchBuilder matchBuilder = new MatchBuilder();
    private final RatingPolicy allowAllPolicy = (a, b, waited) -> true;

    @Test
    void armaDosEquiposDeCincoConDiezTicketsIndividuales() {
        var result = matchBuilder.buildMatch(diezTickets(), allowAllPolicy, NOW);

        assertThat(result).isPresent();
        assertThat(result.get().teamA().players()).hasSize(5);
        assertThat(result.get().teamB().players()).hasSize(5);
        assertThat(result.get().tickets()).hasSize(10);
    }

    @Test
    void noArmaPartidaSiHayMenosDeDiezJugadores() {
        List<Ticket> tickets = diezTickets().subList(0, 9);

        var result = matchBuilder.buildMatch(tickets, allowAllPolicy, NOW);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Voraz §9.5: el ancla (más antiguo) encabeza el grupo formado")
    void elAnclaMasAntiguoEncabezaElGrupo() {
        List<Ticket> tickets = new ArrayList<>();
        tickets.add(ticket("t-0", "p-0", NOW.minusSeconds(60)));
        for (int i = 1; i < 10; i++) {
            tickets.add(ticket("t-" + i, "p-" + i, NOW.minusSeconds(60 - i)));
        }

        var result = matchBuilder.buildMatch(tickets, allowAllPolicy, NOW);

        assertThat(result).isPresent();
        assertThat(result.get().tickets()).first().satisfies(t ->
                assertThat(t.id().value()).isEqualTo("t-0"));
    }

    @Test
    @DisplayName("Voraz §9.5: un ticket incompatible con el ancla no se agrega y no hay grupo")
    void unTicketIncompatibleConElAnclaBloqueaElGrupo() {
        List<Ticket> tickets = new ArrayList<>();
        tickets.add(ticket("t-0", "p-0", NOW));
        for (int i = 1; i < 10; i++) {
            tickets.add(ticket("t-" + i, "p-" + i, NOW));
        }
        RatingPolicy soloPares = (a, b, waited) -> a.party().size() == 2 || b.party().size() == 2;

        var result = matchBuilder.buildMatch(tickets, soloPares, NOW);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Voraz §9.5: la espera se toma como el máximo de ambos tickets")
    void laEsperaSeTomaComoElMaximoDeAmbos() {
        List<Ticket> tickets = new ArrayList<>();
        tickets.add(ticket("t-0", "p-0", NOW));
        for (int i = 1; i < 10; i++) {
            tickets.add(ticket("t-" + i, "p-" + i, NOW));
        }
        List<Long> esperas = new ArrayList<>();
        RatingPolicy registra = (a, b, waited) -> {
            esperas.add(waited);
            return true;
        };

        matchBuilder.buildMatch(tickets, registra, NOW);

        assertThat(esperas).isNotEmpty();
        assertThat(esperas).allSatisfy(espera -> assertThat(espera).isZero());
    }

    // -- utilidades -----------------------------------------------------------

    private List<Ticket> diezTickets() {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tickets.add(ticket("t-" + i, "p-" + i, NOW));
        }
        return tickets;
    }

    private Ticket ticket(String id, String jugador, Instant creada) {
        Party party = new Party(new PartyId("party-" + id), List.of(new PlayerId(jugador)));
        return new Ticket(new TicketId(id), party, GameMode.RANKED, "sa-east", 30, creada);
    }
}
