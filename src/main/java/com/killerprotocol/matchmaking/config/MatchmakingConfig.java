package com.killerprotocol.matchmaking.config;

import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.in.ReconnectUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.application.port.out.ServerAllocator;
import com.killerprotocol.matchmaking.application.service.CancelService;
import com.killerprotocol.matchmaking.application.service.CycleSettings;
import com.killerprotocol.matchmaking.application.service.FindMatchService;
import com.killerprotocol.matchmaking.application.service.FinishPartidaService;
import com.killerprotocol.matchmaking.application.service.GetTicketService;
import com.killerprotocol.matchmaking.application.service.MatchBuilder;
import com.killerprotocol.matchmaking.application.service.ReconnectService;
import com.killerprotocol.matchmaking.application.service.RunCycleService;
import com.killerprotocol.matchmaking.domain.builder.DefaultPartidaBuilderFactory;
import com.killerprotocol.matchmaking.domain.builder.PartidaBuilderFactory;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.policy.ConfiguredRatingPolicyFactory;
import com.killerprotocol.matchmaking.domain.policy.PolicySettings;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicies;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicyCreator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MatchmakingConfig {

    @Bean
    FindMatchUseCase findMatchUseCase(MatchmakingStore store, RatingProvider ratings) {
        return new FindMatchService(store, ratings);
    }

    @Bean
    CancelUseCase cancelUseCase(MatchmakingStore store, EventPublisher events) {
        return new CancelService(store, events);
    }

    @Bean
    GetTicketUseCase getTicketUseCase(MatchmakingStore store) {
        return new GetTicketService(store);
    }

    @Bean
    ReconnectUseCase reconnectUseCase(MatchmakingStore store) {
        return new ReconnectService(store);
    }

    @Bean
    FinishPartidaUseCase finishPartidaUseCase(MatchmakingStore store) {
        return new FinishPartidaService(store);
    }

    @Bean
    MatchBuilder matchBuilder() {
        return new MatchBuilder();
    }

    @Bean
    PartidaBuilderFactory partidaBuilderFactory() {
        return new DefaultPartidaBuilderFactory();
    }

    @Bean
    CycleSettings cycleSettings(
            @Value("${matchmaking.cycle.full:false}") boolean cycleFull,
            @Value("${matchmaking.max-wait-sec.ranked:300}") int maxWaitRanked,
            @Value("${matchmaking.max-wait-sec.arcade:120}") int maxWaitArcade,
            @Value("${matchmaking.rating.default:1000}") int defaultRating) {
        return cycleFull
                ? CycleSettings.full(maxWaitRanked, maxWaitArcade, defaultRating)
                : CycleSettings.disabled();
    }

    @Bean
    java.time.Clock cycleClock() {
        return java.time.Clock.systemUTC();
    }

    @Bean
    Map<GameMode, java.util.function.Supplier<com.killerprotocol.matchmaking.domain.builder.PartidaBuilder>>
            partidaBuilders(PartidaBuilderFactory factory) {
        Map<GameMode, java.util.function.Supplier<com.killerprotocol.matchmaking.domain.builder.PartidaBuilder>>
                builders = new EnumMap<>(GameMode.class);
        for (GameMode mode : GameMode.values()) {
            builders.put(mode, () -> factory.create(mode));
        }
        return Map.copyOf(builders);
    }

    @Bean
    RunCycleUseCase runCycleUseCase(MatchmakingStore store, ServerAllocator servers, EventPublisher events,
                                    RatingProvider ratings, RatingPolicies policies,
                                    MatchBuilder matchBuilder, PartidaBuilderFactory builderFactory,
                                    CycleSettings settings, java.time.Clock clock,
                                    @Value("${matchmaking.maps.ranked:Bunker,Refinery,Terminal}") List<String> rankedMaps,
                                    @Value("${matchmaking.maps.arcade:Arena,Docks}") List<String> arcadeMaps) {
        Map<GameMode, java.util.function.Supplier<com.killerprotocol.matchmaking.domain.builder.PartidaBuilder>>
                builders = new EnumMap<>(GameMode.class);
        for (GameMode mode : GameMode.values()) {
            builders.put(mode, () -> builderFactory.create(mode));
        }
        return new RunCycleService(store, servers, events, ratings, policies, builders, settings, clock,
                matchBuilder, rankedMaps, arcadeMaps);
    }

    @Bean
    RatingPolicies ratingPolicies(
            @Value("${matchmaking.policy.ranked.base-gap:100}") int baseGap,
            @Value("${matchmaking.policy.ranked.growth-per-sec:2.0}") double growthPerSec,
            @Value("${matchmaking.policy.arcade.max-latency-ms:120}") int maxLatencyMs) {
        PolicySettings settings = new PolicySettings(
                new PolicySettings.RankedSettings(baseGap, growthPerSec),
                new PolicySettings.ArcadeSettings(maxLatencyMs));
        RatingPolicyCreator factory = new ConfiguredRatingPolicyFactory(settings);
        Map<GameMode, RatingPolicy> policies = new EnumMap<>(GameMode.class);
        for (GameMode mode : GameMode.values()) {
            policies.put(mode, factory.create(mode));
        }
        return new RatingPolicies(policies);
    }
}
