package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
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

public class RunCycleService implements RunCycleUseCase {

    public static final long DEFAULT_CYCLE_DELAY_MS = 2000;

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

    public RunCycleService(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                           RatingProvider ratings, RatingPolicies policies,
                           Map<GameMode, java.util.function.Supplier<PartidaBuilder>> builders,
                           CycleSettings settings, Clock clock, MatchBuilder matchBuilder,
                           List<String> rankedMaps, List<String> arcadeMaps) {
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
        List<Partida> created = new ArrayList<>();
        Instant now = clock.instant();
        for (GameMode mode : GameMode.values()) {
            Set<String> regions = new LinkedHashSet<>();
            store.findWaiting(mode).forEach(ticket -> regions.add(ticket.region()));
            for (String region : regions) {

                expirarVencidos(mode, region, now);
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
        for (Ticket ticket : match.tickets()) {
            for (PlayerId player : ticket.party().members()) {
                jugadores.add(new com.killerprotocol.matchmaking.domain.model.Jugador(
                        player, ticket.rating()));
            }
        }
        return List.copyOf(jugadores);
    }

    private void expirarVencidos(GameMode mode, String region, Instant now) {
        long maxWaitSec = settings.maxWaitSec(mode);
        if (maxWaitSec <= 0) {
            return;
        }
        for (Ticket ticket : store.findWaiting(mode, region)) {
            if (ticket.waitedSec(now) > maxWaitSec) {
                ticket.expirar();
                store.save(ticket);
                events.ticketExpirado(ticket);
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
        System.err.printf("Ciclo %s/%s: no se pudo formar la partida: %s%n",
                mode, region, e.getMessage());
    }

    private void logOmitido(Ticket ticket, RatingUnavailableException e) {
        System.err.printf("Ticket %s omitido en el ciclo: %s%n", ticket.id().value(), e.getMessage());
    }

    private String chooseMap(GameMode mode, int index) {
        List<String> maps = mode == GameMode.RANKED ? rankedMaps : arcadeMaps;
        if (maps.isEmpty()) {
            throw new IllegalStateException("Debe existir al menos un mapa configurado para " + mode);
        }
        return maps.get(index % maps.size());
    }
}
