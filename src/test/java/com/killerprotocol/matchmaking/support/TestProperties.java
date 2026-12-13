package com.killerprotocol.matchmaking.support;

import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import java.util.List;

public final class TestProperties {

    private TestProperties() {
    }

    public static MatchmakingProperties porDefecto() {
        return porDefecto("", 2000, false, "memory");
    }

    public static MatchmakingProperties porDefecto(String internalToken, long cycleDelayMs,
                                                   boolean cycleFull, String broker) {
        return new MatchmakingProperties(
                8082,
                internalToken,
                cycleDelayMs,
                new MatchmakingProperties.CycleSettingsProperties(cycleFull, 300, 120),
                new MatchmakingProperties.EventsProperties(broker, 3, 200,
                        new MatchmakingProperties.RabbitProperties(false)),
                new MatchmakingProperties.MaxWaitProperties(300, 120),
                "sa-east",
                new MatchmakingProperties.MapsProperties(
                        List.of("Bunker", "Refinery", "Terminal"), List.of("Arena", "Docks")),
                new MatchmakingProperties.RatingProperties(1000, 60),
                new MatchmakingProperties.PolicyProperties(
                        new MatchmakingProperties.RankedPolicyProperties(100, 2.0),
                        new MatchmakingProperties.ArcadePolicyProperties(120)),
                3,
                new MatchmakingProperties.ClientsProperties(3, 100),
                new MatchmakingProperties.LockProperties(true, "matchmaking-cycle",
                        java.time.Duration.ofSeconds(10), java.time.Duration.ZERO));
    }
}