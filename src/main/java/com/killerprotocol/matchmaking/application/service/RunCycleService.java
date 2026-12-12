package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleWithMetricsUseCase;
import com.killerprotocol.matchmaking.application.port.out.CycleMetricsCollector;
import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.application.port.out.ServerAllocator;
import com.killerprotocol.matchmaking.domain.builder.DefaultPartidaBuilderFactory;
import com.killerprotocol.matchmaking.domain.builder.PartidaBuilder;
import com.killerprotocol.matchmaking.domain.builder.PartidaBuilderFactory;
import com.killerprotocol.matchmaking.domain.exception.NoServerAvailableException;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.exception.TicketConflictException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicies;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RunCycleService implements RunCycleUseCase, RunCycleWithMetricsUseCase {

    public static final long DEFAULT_CYCLE_DELAY_MS = 2000;

    private static final Logger log = LoggerFactory.getLogger(RunCycleService.class);

    private final MatchmakingStore store;
    private final ServerAllocator servers;
    private final EventPublisher events;
    private final RatingProvider ratings;
    private final RatingPolicies policies;
    private final Map<GameMode, java.util.function.Supplier<PartidaBuilder>> builders;
    private final CycleSettings settings;
    private final Clock clock;
    private final MatchBuilder matchBuilder;
    private final List<String> rankedMaps;
    private final List<String> arcadeMaps;
    private final CycleMetricsCollector metricas;

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingProvider ratings, RatingPolicies policies,
                           Map<GameMode, java.util.function.Supplier<PartidaBuilder>> builders,
                           CycleSettings settings, Clock clock, MatchBuilder matchBuilder,
                           List<String> rankedMaps, List<String> arcadeMaps) {
        this(store, servers, events, ratings, policies, builders, settings, clock, matchBuilder,
                rankedMaps, arcadeMaps, CycleMetricsCollector.NONE);
    }

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingProvider ratings, RatingPolicies policies,
                           Map<GameMode, java.util.function.Supplier<PartidaBuilder>> builders,
                           CycleSettings settings, Clock clock, MatchBuilder matchBuilder,
                           List<String> rankedMaps, List<String> arcadeMaps,
                           CycleMetricsCollector metricas) {
        this.store = store;
        this.servers = servers;
        this.events = events;
        this.ratings = ratings;
        this.policies = policies;
        this.builders = Map.copyOf(builders);
        this.settings = settings;
        this.clock = clock;
        this.matchBuilder = matchBuilder;
        this.rankedMaps = List.copyOf(rankedMaps);
        this.arcadeMaps = List.copyOf(arcadeMaps);
        this.metricas = metricas;
    }

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingProvider ratings, RatingPolicies policies,
                           Map<GameMode, java.util.function.Supplier<PartidaBuilder>> builders,
                           CycleSettings settings, Clock clock) {
        this(store, servers, events, ratings, policies, builders, settings, clock,
                new MatchBuilder(), List.of("Bunker", "Refinery", "Terminal"), List.of("Arena", "Docks"));
    }

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingPolicies policies, MatchBuilder matchBuilder,
                           PartidaBuilderFactory builderFactory,
                           List<String> rankedMaps, List<String> arcadeMaps) {
        this(store, servers, events, null, policies,
                Map.of(GameMode.RANKED, () -> builderFactory.create(GameMode.RANKED),
                        GameMode.ARCADE, () -> builderFactory.create(GameMode.ARCADE)),
                CycleSettings.disabled(), Clock.systemUTC(), matchBuilder, rankedMaps, arcadeMaps);
    }

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingPolicies policies,
                           List<String> rankedMaps, List<String> arcadeMaps) {
        this(store, servers, events, policies, new MatchBuilder(), new DefaultPartidaBuilderFactory(),
                rankedMaps, arcadeMaps);
    }

    @Override
    public List<Partida> runCycle() {
        return ejecutar();
    }

    @Override
    public List<Partida> runCycle(ObservadorDuracion observador) {
        long inicio = System.nanoTime();
        try {
            return ejecutar();
        } finally {
            long duracionMs = (System.nanoTime() - inicio) / 1_000_000;
            observador.duracionMs(duracionMs);
            metricas.registrarDuracionMs(duracionMs);
        }
    }

    private List<Partida> ejecutar() {
        List<Partida> created = new ArrayList<>();
        List<GameMode> expirados = new ArrayList<>();
        Instant now = clock.instant();
        for (GameMode mode : GameMode.values()) {
            Set<String> regions = new LinkedHashSet<>();
            store.findWaiting(mode).forEach(ticket -> regions.add(ticket.region()));
            for (String region : regions) {

                expirarVencidos(mode, region, now, expirados);
                List<Ticket> waiting = new ArrayList<>(store.findWaiting(mode, region));
                waiting = new ArrayList<>(asignarRatingSiCorresponde(mode, waiting, now));

                while (true) {
                    Optional<MatchBuilder.MatchGroup> group =
                            matchBuilder.buildMatch(waiting, policies.forMode(mode), now);
                    if (group.isEmpty()) {
                        break;
                    }
                    MatchBuilder.MatchGroup match = group.get();
                    try {
                        Partida partida = formarPartida(mode, region, match, now, created.size());
                        if (partida != null) {
                            created.add(partida);
                        }
                    } catch (NoServerAvailableException e) {
                        waiting.removeAll(match.tickets());
                        continue;
                    } catch (TicketConflictException e) {
                        waiting.removeAll(match.tickets());
                        continue;
                    } catch (RuntimeException e) {
                        logFalloGrupo(mode, region, e);
                        waiting.removeAll(match.tickets());
                        continue;
                    }

                    waiting.removeAll(match.tickets());
                }
            }
        }
        metricas.registrar(List.copyOf(created), List.copyOf(expirados));
        return List.copyOf(created);
    }

    private Partida formarPartida(GameMode mode, String region, MatchBuilder.MatchGroup match,
                                  Instant now, int mapIndex) {
        String map = chooseMap(mode, mapIndex);
        ServerInfo server = servers.allocate(region);
        try {
            PartidaBuilder builder = builders.get(mode).get();
            Partida partida = builder.id(new PartidaId(UUID.randomUUID().toString()))
                    .mode(mode)
                    .map(map)
                    .region(region)
                    .server(server)
                    .jugadores(jugadoresDelGrupo(match))
                    .teams(match.teamA(), match.teamB())
                    .createdAt(now)
                    .build();

            if (!store.commitMatch(partida, match.tickets())) {
                servers.release(server);
                return null;
            }
            store.saveMatch(partida);
            events.partidaCreada(partida);
            return partida;
        } catch (RuntimeException e) {
            servers.release(server);
            throw e;
        }
    }

    private List<com.killerprotocol.matchmaking.domain.model.Jugador> jugadoresDelGrupo(
            MatchBuilder.MatchGroup match) {
        List<com.killerprotocol.matchmaking.domain.model.Jugador> jugadores = new ArrayList<>();
        List<Ticket> ordenados = new ArrayList<>(match.tickets());
        ordenados.sort(Comparator.comparing(Ticket::createdAt));
        for (Ticket ticket : ordenados) {
            for (PlayerId player : ticket.party().members()) {
                jugadores.add(new com.killerprotocol.matchmaking.domain.model.Jugador(
                        player, ticket.rating()));
            }
        }
        return List.copyOf(jugadores);
    }

    private void expirarVencidos(GameMode mode, String region, Instant now, List<GameMode> expirados) {
        long maxWaitSec = settings.maxWaitSec(mode);
        if (maxWaitSec <= 0) {
            return;
        }
        for (Ticket ticket : store.findWaiting(mode, region)) {
            if (ticket.waitedSec(now) > maxWaitSec) {
                ticket.expirar();
                store.save(ticket);
                events.ticketExpirado(ticket);
                expirados.add(mode);
            }
        }
    }

    private List<Ticket> asignarRatingSiCorresponde(GameMode mode, List<Ticket> waiting, Instant now) {
        if (mode != GameMode.RANKED || ratings == null) {
            return waiting;
        }
        List<Ticket> candidatos = new ArrayList<>();
        for (Ticket ticket : waiting) {
            if (ticket.rating() != null) {
                candidatos.add(ticket);
                continue;
            }
            try {
                int promedio = (int) Math.round(ticket.party().members().stream()
                        .mapToInt(ratings::ratingOf)
                        .average()
                        .orElse(settings.defaultRating()));
                ticket.asignarRating(promedio);
                store.save(ticket);
                candidatos.add(ticket);
            } catch (RatingUnavailableException e) {
                logOmitido(ticket, e);
            }
        }
        return candidatos;
    }

    private void logFalloGrupo(GameMode mode, String region, RuntimeException e) {
        log.warn("Ciclo {}/{}: no se pudo formar la partida: {}", mode, region, e.getMessage(), e);
    }

    private void logOmitido(Ticket ticket, RatingUnavailableException e) {
        log.warn("Ticket {} omitido en el ciclo: {}", ticket.id().value(), e.getMessage());
    }

    private String chooseMap(GameMode mode, int index) {
        List<String> maps = mode == GameMode.RANKED ? rankedMaps : arcadeMaps;
        if (maps.isEmpty()) {
            throw new IllegalStateException("Debe existir al menos un mapa configurado para " + mode);
        }
        return maps.get(index % maps.size());
    }
}
