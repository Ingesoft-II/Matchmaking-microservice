package com.killerprotocol.matchmaking.adapter.out.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.demo.StubServers;
import com.killerprotocol.matchmaking.domain.exception.NoServerAvailableException;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.support.TestProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrchestratorHttpTest {

    private static StubServers stubs;

    private OrchestratorHttp allocator;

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
    void crearAllocator() {
        MatchmakingProperties properties = TestProperties.porDefecto("token-test", 2000, false, "memory");
        allocator = new OrchestratorHttp(stubs.orquestadorUrl(), 500, 1500, properties);
        stubs.setOrquestadorStatus(StubServers.Status.OK);
        stubs.limpiarReservas();
    }

    @Test
    void asignaServidorCuandoElOrquestadorResponde200() {
        ServerInfo server = allocator.allocate("sa-east");
        assertThat(server).isNotNull();
        assertThat(server.serverId()).startsWith("gs-");
        assertThat(server.host()).isNotBlank();
        assertThat(server.port()).isEqualTo(27015);
        assertThat(server.token()).isNotBlank();
        assertThat(stubs.reservasActivas()).isEqualTo(1);
    }

    @Test
    void liberaLaReservaAlLlamarRelease() {
        ServerInfo server = allocator.allocate("sa-east");
        assertThat(stubs.reservasActivas()).isEqualTo(1);
        allocator.release(server);
        assertThat(stubs.reservasActivas()).isZero();
    }

    @Test
    void lanzaNoServerAvailableCuandoElOrquestadorResponde503() {
        stubs.setOrquestadorStatus(StubServers.Status.SERVER_UNAVAILABLE);
        assertThatThrownBy(() -> allocator.allocate("sa-east"))
                .isInstanceOf(NoServerAvailableException.class)
                .hasMessageContaining("sa-east");
    }

    @Test
    void elCicloSigueCuandoNoHayServidor() {
        stubs.setOrquestadorStatus(StubServers.Status.SERVER_UNAVAILABLE);
        try {
            assertThatThrownBy(() -> allocator.allocate("sa-east"))
                    .isInstanceOf(NoServerAvailableException.class);
            stubs.setOrquestadorStatus(StubServers.Status.OK);
            ServerInfo server = allocator.allocate("sa-east");
            assertThat(server).isNotNull();
            assertThat(stubs.reservasActivas()).isEqualTo(1);
        } finally {
            stubs.setOrquestadorStatus(StubServers.Status.OK);
        }
    }

    @Test
    void lanzaIllegalArgumentExceptionCuandoLaRegionEsVacia() {
        assertThatThrownBy(() -> allocator.allocate(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}