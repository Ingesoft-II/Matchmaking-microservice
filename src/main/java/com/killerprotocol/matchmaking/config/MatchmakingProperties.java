package com.killerprotocol.matchmaking.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "matchmaking")
public record MatchmakingProperties(
        @DefaultValue("8082") int port,
        @DefaultValue("") String internalToken,
        @DefaultValue("2000") long cycleDelayMs,
        @DefaultValue CycleSettingsProperties cycle,
        @DefaultValue EventsProperties events,
        @DefaultValue MaxWaitProperties maxWaitSec,
        @DefaultValue("sa-east") String regionDefault,
        @DefaultValue MapsProperties maps,
        @DefaultValue RatingProperties rating,
        @DefaultValue PolicyProperties policy,
        @DefaultValue("3") int partidaTtlHours,
        @DefaultValue ClientsProperties clients,
        @DefaultValue LockProperties lock) {

    public record CycleSettingsProperties(
            @DefaultValue("false") boolean full,
            @DefaultValue("300") int maxWaitSecRanked,
            @DefaultValue("120") int maxWaitSecArcade) {
    }

    public record EventsProperties(
            @DefaultValue("memory") String broker,
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("200") long initialBackoffMs,
            @DefaultValue RabbitProperties rabbit) {
    }

    public record RabbitProperties(
            @DefaultValue("false") boolean publisherConfirms) {
    }

    public record MaxWaitProperties(
            @DefaultValue("300") int ranked,
            @DefaultValue("120") int arcade) {
    }

    public record MapsProperties(
            @DefaultValue({"Bunker", "Refinery", "Terminal"}) List<String> ranked,
            @DefaultValue({"Arena", "Docks"}) List<String> arcade) {
    }

    public record RatingProperties(
            @DefaultValue("1000") int defaultRating,
            @DefaultValue("60") long cacheTtlSec) {
    }

    public record PolicyProperties(
            @DefaultValue RankedPolicyProperties ranked,
            @DefaultValue ArcadePolicyProperties arcade) {
    }

    public record RankedPolicyProperties(
            @DefaultValue("100") int baseGap,
            @DefaultValue("2.0") double growthPerSec) {
    }

    public record ArcadePolicyProperties(
            @DefaultValue("120") int maxLatencyMs) {
    }

    public record ClientsProperties(
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("100") long initialBackoffMs) {
    }

    public record LockProperties(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("matchmaking-cycle") String name,
            @DefaultValue("10s") Duration lockAtMostFor,
            @DefaultValue("0s") Duration lockAtLeastFor) {
    }

    public Duration eventsInitialBackoff() {
        return Duration.ofMillis(events.initialBackoffMs());
    }

    public Duration clientsInitialBackoff() {
        return Duration.ofMillis(clients.initialBackoffMs());
    }
}