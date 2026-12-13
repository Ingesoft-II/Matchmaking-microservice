package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.adapter.out.progress.ProgressClient;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.demo.StubServers;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.support.TestProperties;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProgressClientStubTest {

    private StubServers stubs;
    private ProgressClient client;

    @BeforeEach
    void setUp() {
        stubs = new StubServers();
        stubs.start();
        MatchmakingProperties properties =
                TestProperties.porDefecto("token-b4", 2000, true, "memory");
        client = new ProgressClient(stubs.progresoUrl(), 500, 1500, properties, Optional.empty());
    }

    @AfterEach
    void tearDown() {
        stubs.stop();
    }

    @Test
    void devuelveElRatingDelServidorCuandoExiste() {
        int rating = client.ratingOf(new PlayerId("p-1"));

        assertThat(rating).isBetween(1000, 1499);
        assertThat(stubs.solicitudesProgreso()).isEqualTo(1);
    }

    @Test
    void jugadorDesconocidoDevuelveElRatingPorDefecto() {
        int rating = client.ratingOf(new PlayerId("desconocido-p-1"));

        assertThat(rating).isEqualTo(1000);
        assertThat(stubs.solicitudesProgreso()).isEqualTo(1);
    }

    @Test
    void servidorNoDisponibleAgotaLosReintentosYLanzaRatingUnavailable() {
        assertThatThrownBy(() -> client.ratingOf(new PlayerId("caidos-p-1")))
                .isInstanceOf(RatingUnavailableException.class)
                .hasMessageContaining("Progreso no disponible");

        assertThat(stubs.solicitudesProgreso()).isEqualTo(3);
    }

    @Test
    void elJugadorNuloLanzaIllegalArgumentExceptionSinLlamarAlServicio() {
        assertThatThrownBy(() -> client.ratingOf(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nulo");

        assertThat(stubs.solicitudesProgreso()).isZero();
    }
}