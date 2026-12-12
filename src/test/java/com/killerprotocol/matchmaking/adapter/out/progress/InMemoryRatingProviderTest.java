package com.killerprotocol.matchmaking.adapter.out.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class InMemoryRatingProviderTest {

    private InMemoryRatingProvider providerConDefault(int defaultRating) {
        MatchmakingProperties properties = new MatchmakingProperties(
                8082, "", 2000,
                new MatchmakingProperties.CycleSettingsProperties(false, 300, 120),
                new MatchmakingProperties.EventsProperties("memory", 3, 200,
                        new MatchmakingProperties.RabbitProperties(false)),
                new MatchmakingProperties.MaxWaitProperties(300, 120),
                "sa-east",
                new MatchmakingProperties.MapsProperties(List.of("Bunker"), List.of("Arena")),
                new MatchmakingProperties.RatingProperties(defaultRating, 60),
                new MatchmakingProperties.PolicyProperties(
                        new MatchmakingProperties.RankedPolicyProperties(100, 2.0),
                        new MatchmakingProperties.ArcadePolicyProperties(120)),
                3,
                new MatchmakingProperties.ClientsProperties(3, 100),
                new MatchmakingProperties.LockProperties(true, "matchmaking-cycle",
                        Duration.ofSeconds(10), Duration.ZERO));
        return new InMemoryRatingProvider(properties);
    }

    @Test
    void devuelveElRatingPorDefectoConfiguradoParaCualquierJugador() {
        InMemoryRatingProvider provider = providerConDefault(1000);

        assertThat(provider.ratingOf(new PlayerId("p-1"))).isEqualTo(1000);
        assertThat(provider.ratingOf(new PlayerId("p-desconocido"))).isEqualTo(1000);
    }

    @Test
    void respetaUnRatingPorDefectoPersonalizado() {
        InMemoryRatingProvider provider = providerConDefault(1234);

        assertThat(provider.ratingOf(new PlayerId("p-1"))).isEqualTo(1234);
    }
}