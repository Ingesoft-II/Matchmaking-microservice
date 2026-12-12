package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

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
import com.killerprotocol.matchmaking.domain.policy.ArcadePolicy;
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

class RunCycleServiceArcadeTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    private final InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();

    @Test
    @DisplayName("RF_04: ARCADE forma la partida con verifyNoInteractions sobre RatingProvider")
    void arcadeFormaPartidaSinConsultarRating() {
        RatingProvider ratings = mock(RatingProvider.class);
        for (int i = 0; i < 10; i++) {
            agregar(new PlayerId("p-" + i), AHORA);
        }

        RunCycleService service = service(ratings, new ArcadePolicy(120), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        Partida partida = partidas.getFirst();
        assertThat(partida.modo()).isEqualTo(GameMode.ARCADE);
        assertThat(partida.equipoA()).hasSize(5);
        assertThat(partida.equipoB()).hasSize(5);
        verifyNoInteractions(ratings);

        assertThat(store.findAll()).allSatisfy(ticket ->
                assertThat(ticket.rating()).isNull());
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    @DisplayName("RF_04: el rating no existe en ARCADE aunque Progreso tuviera datos")
    void elRatingNoSeAsignaNiSeUsaEnArcade() {
        RatingProvider ratings = mock(RatingProvider.class);
        for (int i = 0; i < 10; i++) {
            agregar(new PlayerId("p-" + i), AHORA);
        }

        RunCycleService service = service(ratings, new ArcadePolicy(120), AHORA);
        service.runCycle();

        verifyNoInteractions(ratings);
        assertThat(store.findAll()).hasSize(10);
        assertThat(store.findAll()).allSatisfy(ticket ->
                assertThat(ticket.rating()).isNull());
    }

    @Test
    @DisplayName("RF_04: la latencia alta sí excluye tickets (ArcadePolicy real)")
    void laLatenciaAltaExcluyeTickets() {
        RatingProvider ratings = mock(RatingProvider.class);
        for (int i = 0; i < 9; i++) {
            agregar(new PlayerId("p-" + i), 38, AHORA);
        }
        agregar(new PlayerId("p-9"), 500, AHORA); // latencia 500 > umbral 120

        RunCycleService service = service(ratings, new ArcadePolicy(120), AHORA);
        var partidas = service.runCycle();

        assertThat(partidas).isEmpty();
        assertThat(store.findWaiting(GameMode.ARCADE)).hasSize(10);
        verifyNoInteractions(ratings);
    }

    // -- utilidades -----------------------------------------------------------

    private void agregar(PlayerId jugador, int latenciaMs, Instant creada) {
        Party party = new Party(new PartyId("party-" + jugador.value()), List.of(jugador));
        Ticket ticket = new Ticket(new TicketId("ticket-" + jugador.value()), party, GameMode.ARCADE,
                "sa-east", latenciaMs, creada);
        store.save(ticket);
    }

    private void agregar(PlayerId jugador, Instant creada) {
        agregar(jugador, 38, creada);
    }

    private RunCycleService service(RatingProvider ratings, RatingPolicy arcade, Instant ahora) {
        RatingPolicy ranked = (a, b, waited) -> true;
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