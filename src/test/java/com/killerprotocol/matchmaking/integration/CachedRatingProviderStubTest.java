package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.progress.CachedRatingProvider;
import com.killerprotocol.matchmaking.adapter.out.progress.MeteredRatingProvider;
import com.killerprotocol.matchmaking.adapter.out.progress.ProgressClient;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.demo.StubServers;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.support.TestProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CachedRatingProviderStubTest {

    private StubServers stubs;
    private MeteredRatingProvider medido;
    private CachedRatingProvider cacheado;
    private final AtomicReference<Instant> reloj = new AtomicReference<>(Instant.parse("2026-12-13T00:00:00Z"));

    @BeforeEach
    void setUp() {
        stubs = new StubServers();
        stubs.start();
        MatchmakingProperties properties =
                TestProperties.porDefecto("token-b4", 2000, true, "memory");
        medido = new MeteredRatingProvider(
                new ProgressClient(stubs.progresoUrl(), 500, 1500, properties, Optional.empty()));

            Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return reloj.get();
            }
        };
        cacheado = new CachedRatingProvider(medido, properties, new SimpleMeterRegistry(), clock);
    }

    @AfterEach
    void tearDown() {
        stubs.stop();
    }

    @Test
    void laPrimeraConsultaVaAProgresoYLaSegundaSaleDeLaCache() {
        PlayerId jugador = new PlayerId("p-cache");

        int primera = cacheado.ratingOf(jugador);
        assertThat(primera).isBetween(1000, 1499);
        assertThat(medido.totalLlamadas()).isEqualTo(1);

        int segunda = cacheado.ratingOf(jugador);
        assertThat(segunda).isEqualTo(primera);
        assertThat(medido.totalLlamadas()).isEqualTo(1);
    }

    @Test
    void conProgresoCaidoYEntradaExpiradaSeSirveElUltimoValorConocido() {
        PlayerId jugador = new PlayerId("p-cache-caido");
        int inicial = cacheado.ratingOf(jugador);

        stubs.setProgresoStatus(StubServers.Status.SERVER_UNAVAILABLE);
        try {
            reloj.set(reloj.get().plusSeconds(61));
            int durante = cacheado.ratingOf(jugador);
            assertThat(durante).isEqualTo(inicial);
            assertThat(medido.totalLlamadas()).isEqualTo(2);
        } finally {
            stubs.setProgresoStatus(StubServers.Status.OK);
        }
    }
}