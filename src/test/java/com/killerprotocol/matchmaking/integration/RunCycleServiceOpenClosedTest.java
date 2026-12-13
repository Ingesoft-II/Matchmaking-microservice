package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryEventPublisher;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryServerAllocator;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.application.service.CycleSettings;
import com.killerprotocol.matchmaking.application.service.RunCycleService;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.domain.policy.RankedPolicy;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicies;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RunCycleServiceOpenClosedTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    private final InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();

    static final class AlwaysCompatiblePolicy implements RatingPolicy {
        @Override
        public boolean canMatch(Ticket a, Ticket b, long waitedSec) {
            return true;
        }
    }

    @Test
    @DisplayName("Abierto/Cerrado: una política nueva forma la partida con ratings muy distintos")
    void unaPoliticaNuevaFormaPartidaConRatingsMuyDistintos() {
        RatingProvider ratings = playerId -> {
            if (playerId.value().equals("p-9")) {
                return 2000;
            }
            return 1000;
        };
        for (int i = 0; i < 9; i++) {
            agregar(new PlayerId("p-" + i), AHORA);
        }
        agregar(new PlayerId("p-9"), AHORA);

        RunCycleService conPoliticaEstricta = service(ratings, new RankedPolicy(100, 2.0), AHORA);
        assertThat(conPoliticaEstricta.runCycle()).isEmpty();

        RunCycleService conPoliticaNueva = service(ratings, new AlwaysCompatiblePolicy(), AHORA);
        var partidas = conPoliticaNueva.runCycle();

        assertThat(partidas).hasSize(1);
        Partida partida = partidas.getFirst();
        assertThat(partida.modo()).isEqualTo(GameMode.RANKED);
        assertThat(partida.todosLosJugadores()).hasSize(10);
        assertThat(store.findWaiting(GameMode.RANKED)).isEmpty();
    }

    @Test
    @DisplayName("Abierto/Cerrado: la política nueva no afecta al modo ARCADE")
    void laPoliticaNuevaNoAfectaAlModoArcade() {
        RatingProvider ratings = playerId -> 1000;
        for (int i = 0; i < 10; i++) {
            agregar(new PlayerId("p-" + i), GameMode.ARCADE, AHORA);
        }

        RunCycleService service = service(ratings, new AlwaysCompatiblePolicy(), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        assertThat(partidas.getFirst().modo()).isEqualTo(GameMode.ARCADE);
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    // -- utilidades -----------------------------------------------------------

    private void agregar(PlayerId jugador, Instant creada) {
        agregar(jugador, GameMode.RANKED, creada);
    }

    private void agregar(PlayerId jugador, GameMode modo, Instant creada) {
        Party party = new Party(new PartyId("party-" + jugador.value()), List.of(jugador));
        Ticket ticket = new Ticket(new TicketId("ticket-" + jugador.value()), party, modo,
                "sa-east", 38, creada);
        store.save(ticket);
    }

    private RunCycleService service(RatingProvider ratings, RatingPolicy ranked, Instant ahora) {
        RatingPolicy arcade = (a, b, waited) -> true;
        return new RunCycleService(store, new InMemoryServerAllocator(), new InMemoryEventPublisher(),
                ratings, policies(ranked, arcade), builders(),
                CycleSettings.full(300, 120, 1000), Clock.fixed(ahora, ZoneOffset.UTC));
    }

    private RatingPolicies policies(RatingPolicy ranked, RatingPolicy arcade) {
        return new RatingPolicies(Map.of(GameMode.RANKED, ranked, GameMode.ARCADE, arcade));
    }

    private Map<GameMode, Supplier<com.killerprotocol.matchmaking.domain.builder.PartidaBuilder>> builders() {
        return Map.of(
                GameMode.RANKED, com.killerprotocol.matchmaking.domain.builder.PartidaClasificatoriaBuilder::new,
                GameMode.ARCADE, com.killerprotocol.matchmaking.domain.builder.PartidaArcadeBuilder::new);
    }
}