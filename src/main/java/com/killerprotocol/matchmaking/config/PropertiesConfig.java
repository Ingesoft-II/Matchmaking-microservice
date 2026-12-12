package com.killerprotocol.matchmaking.config;

import java.util.List;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class PropertiesConfig {

    @Bean
    MatchmakingProperties matchmakingProperties(Environment environment) {
        return Binder.get(environment)
                .bind("matchmaking", MatchmakingProperties.class)
                .orElseGet(() -> new MatchmakingProperties(
                        8082, "", 2000,
                        new MatchmakingProperties.CycleSettingsProperties(false, 300, 120),
                        new MatchmakingProperties.EventsProperties("memory", 3, 200,
                                new MatchmakingProperties.RabbitProperties(false)),
                        new MatchmakingProperties.MaxWaitProperties(300, 120),
                        "sa-east",
                        new MatchmakingProperties.MapsProperties(
                                List.of("Bunker", "Refinery", "Terminal"),
                                List.of("Arena", "Docks")),
                        new MatchmakingProperties.RatingProperties(1000, 60),
                        new MatchmakingProperties.PolicyProperties(
                                new MatchmakingProperties.RankedPolicyProperties(100, 2.0),
                                new MatchmakingProperties.ArcadePolicyProperties(120)),
                        3,
                        new MatchmakingProperties.ClientsProperties(3, 100),
                        new MatchmakingProperties.LockProperties(true, "matchmaking-cycle",
                                java.time.Duration.ofSeconds(10), java.time.Duration.ZERO)));
    }

    @Bean
    SecurityProperties securityProperties(Environment environment) {
        return Binder.get(environment)
                .bind("security", SecurityProperties.class)
                .orElseGet(() -> new SecurityProperties(
                        new SecurityProperties.CorsConfig(List.of(
                                "http://localhost:8082", "http://localhost:3000",
                                "http://localhost:5173", "http://localhost:5500",
                                "https://client.killerprotocol.com"))));
    }
}