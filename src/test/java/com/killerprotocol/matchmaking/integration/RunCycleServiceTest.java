package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryEventPublisher;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryServerAllocator;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.application.service.CycleSettings;
import com.killerprotocol.matchmaking.application.service.RunCycleService;
import com.killerprotocol.matchmaking.domain.exception.NoServerAvailableException;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicies;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class RunCycleServiceTest {

    private static final Instant CREATED = Instant.parse("2026-10-16T22:10:00Z");

    @Test
    void formaDosEquiposDeCincoCuandoHayDiezJugadoresCompatibles() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        addTickets(store, 10, GameMode.ARCADE);
        var partidas = service(store, (a, b, waited) -> true).runCycle();
        assertThat(partidas).hasSize(1);
        assertThat(partidas.getFirst().equipoA()).hasSize(5);
        assertThat(partidas.getFirst().equipoB()).hasSize(5);
        assertThat(partidas.getFirst().servidor()).isNotNull();
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    void noCreaPartidaConMenosDeDiezJugadores() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        addTickets(store, 9, GameMode.ARCADE);
        assertThat(service(store, (a, b, waited) -> true).runCycle()).isEmpty();
        assertThat(store.findWaiting(GameMode.ARCADE)).hasSize(9);
    }

    @Test
    void unaNuevaStrategySePuedeRegistrarSinModificarElServicioDeCiclo() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        addTickets(store, 10, GameMode.ARCADE);
        AtomicInteger used = new AtomicInteger();
        RatingPolicy seasonalPolicy = (a, b, waited) -> {
            used.incrementAndGet();
            return true;
        };
        assertThat(service(store, seasonalPolicy).runCycle()).hasSize(1);
        assertThat(used.get()).isZero();
    }

    @Test
    void emparejaJugadoresDeLaMismaRegionAunqueLleguenConEspaciosOMayusculas() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        List<String> regiones = List.of("sa-east", " SA-East ", "SA-EAST", "sa-east ", " sa-east");
        for (int i = 0; i < 10; i++) {
            PlayerId player = new PlayerId("player-region-" + i);
            Party party = new Party(new PartyId("party-region-" + i), List.of(player));
            String region = regiones.get(i % regiones.size());
            Ticket ticket = new Ticket(new TicketId("ticket-region-" + i), party, GameMode.ARCADE,
                    region, 38, CREATED);
            store.save(ticket);
        }
        var partidas = service(store, (a, b, waited) -> true).runCycle();
        assertThat(partidas).hasSize(1);
        assertThat(partidas.getFirst().region()).isEqualTo("sa-east");
        assertThat(store.findWaiting(GameMode.ARCADE, " SA-EAST ")).isEmpty();
    }

    @Test
    void asignaRatingPromedioEnCicloParaRanked() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        RatingProvider ratings = playerId -> {
            if (playerId.value().endsWith("-0")) {
                return 1200;
            }
            return 1000;
        };
        addTickets(store, 10, GameMode.RANKED);
        RunCycleService service = fullService(store, ratings, (a, b, waited) -> true);

        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        List<Ticket> todos = store.findAll();
        assertThat(todos).hasSize(10);
        assertThat(todos).allSatisfy(ticket -> assertThat(ticket.rating()).isNotNull());
    }

    @Test
    void arcadeNoConsultaRatingProvider() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        AtomicInteger llamadas = new AtomicInteger();
        RatingProvider ratings = playerId -> {
            llamadas.incrementAndGet();
            return 1000;
        };
        addTickets(store, 10, GameMode.ARCADE);
        RunCycleService service = fullService(store, ratings, (a, b, waited) -> true);

        var partidas = service.runCycle();

        assertThat(partidas).hasSize(1);
        assertThat(llamadas.get()).isZero();
        assertThat(store.findAll()).allSatisfy(ticket -> assertThat(ticket.rating()).isNull());
    }

    @Test
    void expiraTicketsQueSuperanMaxWaitSecYPublicaEvento() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        InMemoryEventPublisher events = new InMemoryEventPublisher();
        addTickets(store, 5, GameMode.ARCADE);
        Clock clock = Clock.fixed(CREATED.plusSeconds(200), ZoneOffset.UTC);
        RunCycleService service = new RunCycleService(store, new InMemoryServerAllocator(), events,
                playerId -> 1000, policies((a, b, waited) -> true), builders(),
                CycleSettings.full(300, 120, 1000), clock);

        service.runCycle();

        assertThat(events.expirados()).hasSize(5);
        assertThat(store.findAll()).allSatisfy(ticket ->
                assertThat(ticket.estado().name()).isEqualTo("EXPIRED"));
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    void sinServidorElGrupoQuedaEnWaiting() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        addTickets(store, 10, GameMode.ARCADE);
        ServerAllocatorSinServidor allocator = new ServerAllocatorSinServidor();
        RunCycleService service = new RunCycleService(store, allocator, new InMemoryEventPublisher(),
                playerId -> 1000, policies((a, b, waited) -> true), builders(),
                CycleSettings.full(300, 120, 1000), Clock.fixed(CREATED, ZoneOffset.UTC));

        var partidas = service.runCycle();

        assertThat(partidas).isEmpty();
        assertThat(store.findWaiting(GameMode.ARCADE)).hasSize(10);
    }

    @Test
    void commitFallidoLiberaElServidorYElGrupoVuelveAWaiting() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore() {
            @Override
            public boolean commitMatch(Partida partida, List<Ticket> tickets) {
                return false;
            }
        };
        addTickets(store, 10, GameMode.ARCADE);
        InMemoryServerAllocator allocator = new InMemoryServerAllocator();
        RunCycleService service = new RunCycleService(store, allocator, new InMemoryEventPublisher(),
                playerId -> 1000, policies((a, b, waited) -> true), builders(),
                CycleSettings.full(300, 120, 1000), Clock.fixed(CREATED, ZoneOffset.UTC));

        var partidas = service.runCycle();

        assertThat(partidas).isEmpty();
        assertThat(allocator.liberados()).hasSize(1);
        assertThat(store.findWaiting(GameMode.ARCADE)).hasSize(10);
    }

    @Test
    void ratingNoDisponibleOmiteElTicketEnElCicloSinDetenerlo() {
        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        addTickets(store, 10, GameMode.RANKED);
        RatingProvider ratings = playerId -> {
            if (playerId.value().equals("player-RANKED-0")) {
                throw new RatingUnavailableException(playerId.value(), "stub 503");
            }
            return 1000;
        };
        RunCycleService service = new RunCycleService(store, new InMemoryServerAllocator(),
                new InMemoryEventPublisher(), ratings, policies((a, b, waited) -> true), builders(),
                CycleSettings.full(300, 120, 1000), Clock.fixed(CREATED, ZoneOffset.UTC));

        var partidas = service.runCycle();

        assertThat(partidas).isEmpty();
        assertThat(store.findWaiting(GameMode.RANKED)).hasSize(10);
    }

    @Test
    void humoDeCargaUnCicloConDosMilTicketsSeEjecutaEnMenosDeMs() {

        InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
        for (int i = 0; i < 2000; i++) {
            PlayerId player = new PlayerId("player-carga-" + i);
            Party party = new Party(new PartyId("party-carga-" + i), List.of(player));
            store.save(new Ticket(new TicketId("ticket-carga-" + i), party, GameMode.ARCADE,
                    "sa-east", 35, CREATED));
        }
        RunCycleService service = new RunCycleService(store, new InMemoryServerAllocator(),
                new InMemoryEventPublisher(),
                playerId -> 1000, policies((a, b, waited) -> true), builders(),
                CycleSettings.full(300, 120, 1000), Clock.fixed(CREATED, ZoneOffset.UTC));

        long inicio = System.nanoTime();
        var partidas = service.runCycle();
        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;

        assertThat(partidas).hasSize(200);
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
        assertThat(duracionMs).isLessThan(500);
    }

    private RunCycleService service(InMemoryMatchmakingStore store, RatingPolicy ranked) {
        RatingPolicy arcade = (a, b, waited) -> true;
        InMemoryServerAllocator allocator = new InMemoryServerAllocator();
        return new RunCycleService(store, allocator, new InMemoryEventPublisher(),
                new RatingPolicies(Map.of(GameMode.RANKED, ranked, GameMode.ARCADE, arcade)),
                List.of("Bunker"), List.of("Arena"));
    }

    private RunCycleService fullService(InMemoryMatchmakingStore store, RatingProvider ratings,
                                        RatingPolicy ranked) {
        return new RunCycleService(store, new InMemoryServerAllocator(), new InMemoryEventPublisher(),
                ratings, policies(ranked), builders(), CycleSettings.full(300, 120, 1000),
                Clock.fixed(CREATED, ZoneOffset.UTC));
    }

    private RatingPolicies policies(RatingPolicy ranked) {
        return new RatingPolicies(Map.of(GameMode.RANKED, ranked, GameMode.ARCADE, (a, b, w) -> true));
    }

    private Map<GameMode, Supplier<com.killerprotocol.matchmaking.domain.builder.PartidaBuilder>> builders() {
        return Map.of(
                GameMode.RANKED, com.killerprotocol.matchmaking.domain.builder.PartidaClasificatoriaBuilder::new,
                GameMode.ARCADE, com.killerprotocol.matchmaking.domain.builder.PartidaArcadeBuilder::new);
    }

    private void addTickets(InMemoryMatchmakingStore store, int count, GameMode mode) {
        for (int i = 0; i < count; i++) {
            PlayerId player = new PlayerId("player-" + mode + "-" + i);
            Party party = new Party(new PartyId("party-" + mode + "-" + i), List.of(player));
            Ticket ticket = new Ticket(new TicketId("ticket-" + mode + "-" + i), party, mode,
                    "sa-east", 40, CREATED);
            store.save(ticket);
        }
    }

    private static class ServerAllocatorSinServidor implements
            com.killerprotocol.matchmaking.application.port.out.ServerAllocator {
        @Override
        public ServerInfo allocate(String region) {
            throw new NoServerAvailableException(region);
        }

        @Override
        public void release(ServerInfo server) {
        }
    }
}
