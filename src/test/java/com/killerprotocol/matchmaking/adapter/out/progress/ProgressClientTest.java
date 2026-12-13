package com.killerprotocol.matchmaking.adapter.out.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.demo.StubServers;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.support.TestProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProgressClientTest {

    private static StubServers stubs;

    private ProgressClient client;

    @BeforeAll
    static void levantarStubs() {
        stubs = new StubServers(0, 0);
        stubs.start();
    }

    @AfterAll
    static void detenerStubs() {
        if (stubs != null) {
            stubs.stop();
        }
    }

    @BeforeEach
    void crearCliente() {
        MatchmakingProperties properties = TestProperties.porDefecto("token-test", 2000, false, "memory");
        client = new ProgressClient(stubs.progresoUrl(), 500, 1500, properties);
        stubs.setProgresoStatus(StubServers.Status.OK);
    }

    @Test
    void devuelveElRatingCuandoProgresoResponde200() {
        int rating = client.ratingOf(new PlayerId("p-1"));
        assertThat(rating).isBetween(1000, 1499);
    }

    @Test
    void usaRatingPorDefectoCuandoProgresoResponde404() {
        int rating = client.ratingOf(new PlayerId("desconocido-jugador"));
        assertThat(rating).isEqualTo(1000);
    }

    @Test
    void lanzaRatingUnavailableCuandoProgresoResponde503() {
        stubs.setProgresoStatus(StubServers.Status.SERVER_UNAVAILABLE);
        assertThatThrownBy(() -> client.ratingOf(new PlayerId("p-1")))
                .isInstanceOf(RatingUnavailableException.class)
                .hasMessageContaining("p-1");
    }

    @Test
    void lanzaRatingUnavailableCuandoElJugadorEsNulo() {
        assertThatThrownBy(() -> client.ratingOf(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}