package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.service.ReconnectService;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReconnectServiceTest {
    private final InMemoryMatchmakingStore store = new InMemoryMatchmakingStore();
    private final ReconnectService service = new ReconnectService(store);

    @Test
    void retornaPartidaSiElJugadorEstaEnEquipoA() {
        PlayerId p1 = new PlayerId("p-1");
        List<Jugador> equipoA = List.of(new Jugador(p1, 1000), new Jugador(new PlayerId("p-2"), 1000),
                new Jugador(new PlayerId("p-3"), 1000), new Jugador(new PlayerId("p-4"), 1000),
                new Jugador(new PlayerId("p-5"), 1000));
        List<Jugador> equipoB = List.of(new Jugador(new PlayerId("p-6"), 1000),
                new Jugador(new PlayerId("p-7"), 1000), new Jugador(new PlayerId("p-8"), 1000),
                new Jugador(new PlayerId("p-9"), 1000), new Jugador(new PlayerId("p-10"), 1000));

        Partida partida = new Partida(
                new PartidaId("m-1"),
                GameMode.RANKED,
                "Bunker",
                "sa-east",
                equipoA,
                equipoB,
                128,
                2400,
                new ReglasAntiCheat(true),
                new ServerInfo("gs-1", "10.0.3.1", 27015, "token-1"),
                Instant.now()
        );
        store.saveMatch(partida);

        var result = service.reconnect(p1);

        assertThat(result).isPresent().contains(partida);
    }

    @Test
    void retornaVacioSiElJugadorNoTienePartidaActiva() {
        var result = service.reconnect(new PlayerId("non-existent"));

        assertThat(result).isEmpty();
    }

    @Test
    void lanzaExcepcionSiJugadorEsNulo() {
        assertThatThrownBy(() -> service.reconnect(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
