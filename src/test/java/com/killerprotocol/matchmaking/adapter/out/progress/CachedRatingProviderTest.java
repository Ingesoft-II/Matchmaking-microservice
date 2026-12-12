package com.killerprotocol.matchmaking.adapter.out.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CachedRatingProviderTest {

    private static final PlayerId P1 = new PlayerId("p-1");
    private static final PlayerId P2 = new PlayerId("p-2");
    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    /** Clock mutable: permite avanzar el tiempo sin esperas reales. */
    private static final class ClockMutable extends Clock {
        private final AtomicReference<Instant> ahora = new AtomicReference<>(AHORA);

        void avanzar(Duration cantidad) {
            ahora.updateAndGet(instant -> instant.plus(cantidad));
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Z");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora.get();
        }
    }

    private final ClockMutable clock = new ClockMutable();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    private CachedRatingProvider proveedorConTtl(int ttlSeg, RatingProvider delegate) {
        MatchmakingProperties properties = new MatchmakingProperties(
                8082, "", 2000,
                new MatchmakingProperties.CycleSettingsProperties(false, 300, 120),
                new MatchmakingProperties.EventsProperties("memory", 3, 200,
                        new MatchmakingProperties.RabbitProperties(false)),
                new MatchmakingProperties.MaxWaitProperties(300, 120),
                "sa-east",
                new MatchmakingProperties.MapsProperties(List.of("Bunker"), List.of("Arena")),
                new MatchmakingProperties.RatingProperties(1000, ttlSeg),
                new MatchmakingProperties.PolicyProperties(
                        new MatchmakingProperties.RankedPolicyProperties(100, 2.0),
                        new MatchmakingProperties.ArcadePolicyProperties(120)),
                3,
                new MatchmakingProperties.ClientsProperties(3, 100),
                new MatchmakingProperties.LockProperties(true, "matchmaking-cycle",
                        Duration.ofSeconds(10), Duration.ZERO));
        return new CachedRatingProvider(delegate, properties, metrics, clock);
    }

    @Test
    void laPrimeraConsultaConsultaAlDelegateYLaSegundaSaleDeLaCache() {
        List<PlayerId> llamadas = new ArrayList<>();
        CachedRatingProvider provider = proveedorConTtl(60, playerId -> {
            llamadas.add(playerId);
            return 1510;
        });

        int primera = provider.ratingOf(P1);
        int segunda = provider.ratingOf(P1);

        assertThat(primera).isEqualTo(1510);
        assertThat(segunda).isEqualTo(1510);
        assertThat(llamadas).containsExactly(P1);
        assertThat(metrics.counter("matchmaking.ratings.cache.miss").count()).isEqualTo(1);
        assertThat(metrics.counter("matchmaking.ratings.cache.hit").count()).isEqualTo(1);
    }

    @Test
    void laEntradaExpiraTrasElTtlYVuelveAConsultarAlDelegate() {
        List<PlayerId> llamadas = new ArrayList<>();
        CachedRatingProvider provider = proveedorConTtl(60, playerId -> {
            llamadas.add(playerId);
            return 1510;
        });

        provider.ratingOf(P1);
        clock.avanzar(Duration.ofSeconds(59));
        provider.ratingOf(P1);
        clock.avanzar(Duration.ofSeconds(2));
        int tercera = provider.ratingOf(P1);

        assertThat(tercera).isEqualTo(1510);
        assertThat(llamadas).hasSize(2);
    }

    @Test
    void siElDelegateFallaDevuelveElUltimoValorConocido() {
        AtomicReference<Boolean> delegateFalla = new AtomicReference<>(false);
        CachedRatingProvider provider = proveedorConTtl(60, playerId -> {
            if (delegateFalla.get()) {
                throw new RatingUnavailableException(playerId.value(), "Progreso caído");
            }
            return 1510;
        });

        provider.ratingOf(P1);
        delegateFalla.set(true);
        int rating = provider.ratingOf(P1);

        assertThat(rating).isEqualTo(1510);
    }

    @Test
    void siElDelegateFallaSinValorConocidoPropagaLaExcepcion() {
        CachedRatingProvider provider = proveedorConTtl(60, playerId -> {
            throw new RatingUnavailableException(playerId.value(), "Progreso caído");
        });

        assertThatThrownBy(() -> provider.ratingOf(P1))
                .isInstanceOf(RatingUnavailableException.class);
    }
}