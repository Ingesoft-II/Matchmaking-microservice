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

class RunCycleServiceRankedTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    private final InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();

    @Test
    @DisplayName("RF_02: forma la partida de 10 con ratings cercanos (ancla y resto compatibles)")
    void formaPartidaConRatingsCercanos() {
        RatingProvider ratings = playerId -> 1000;
        for (int i = 0; i < 10; i++) {
            agregar(new PlayerId("p-" + i), AHORA);
        }

        RunCycleService service = service(ratings, new RankedPolicy(100, 2.0), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        Partida partida = partidas.getFirst();
        assertThat(partida.modo()).isEqualTo(GameMode.RANKED);
        assertThat(partida.equipoA()).hasSize(5);
        assertThat(partida.equipoB()).hasSize(5);
        assertThat(partida.todosLosJugadores()).hasSize(10);
        assertThat(store.findWaiting(GameMode.RANKED)).isEmpty();
    }

    @Test
    @DisplayName("RF_02: deja fuera al ticket demasiado lejos del ancla (Δ > margen con espera 0)")
    void dejaFueraAlTicketDemasiadoLejano() {
        RatingProvider ratings = playerId -> {
            if (playerId.value().equals("p-9")) {
                return 1400;
            }
            return 1000;
        };
        for (int i = 0; i < 9; i++) {
            agregar(new PlayerId("p-" + i), AHORA);
        }
        agregar(new PlayerId("p-9"), AHORA);

        RunCycleService service = service(ratings, new RankedPolicy(100, 2.0), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).isEmpty();
        assertThat(store.findWaiting(GameMode.RANKED)).hasSize(10);
    }

    @Test
    @DisplayName("RF_02: la espera amplía el margen y permite emparejar al ticket lejano en la frontera")
    void laEsperaAmpliaElMargenYPermiteEmparejarAlLejano() {
        RatingProvider ratings = playerId -> {
            if (playerId.value().equals("p-9")) {
                return 1400;
            }
            return 1000;
        };
        Instant creacion = AHORA.minusSeconds(150);
        for (int i = 0; i < 9; i++) {
            agregar(new PlayerId("p-" + i), creacion);
        }
        agregar(new PlayerId("p-9"), creacion);

        RunCycleService service = service(ratings, new RankedPolicy(100, 2.0), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        assertThat(partidas.getFirst().todosLosJugadores()).hasSize(10);
        assertThat(store.findWaiting(GameMode.RANKED)).isEmpty();
    }

    // -- utilidades -----------------------------------------------------------

    private void agregar(PlayerId jugador, Instant creada) {
        Party party = new Party(new PartyId("party-" + jugador.value()), List.of(jugador));
        Ticket ticket = new Ticket(new TicketId("ticket-" + jugador.value()), party, GameMode.RANKED,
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