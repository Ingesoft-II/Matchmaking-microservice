package com.killerprotocol.matchmaking.adapter.out.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.support.TestProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MatchmakingMetricsTest {

    private static final Instant AHORA = Instant.parse("2026-12-11T12:00:00Z");

    private SimpleMeterRegistry registry;
    private InMemoryMatchmakingStore store;
    private MatchmakingMetrics metrics;

    @BeforeEach
    void crearMetricas() {
        registry = new SimpleMeterRegistry();
        store = new InMemoryMatchmakingStore();
        metrics = new MatchmakingMetrics(store, registry, TestProperties.porDefecto());
    }

    @Test
    void publicaLosContadoresDePartidasYTicketsPorModo() {
        metrics.registrar(List.of(partida(GameMode.RANKED, "m-1"), partida(GameMode.RANKED, "m-2")),
                List.of(GameMode.ARCADE));

        assertThat(conteo(MatchmakingMetrics.METRIC_PARTIDAS_CREATED, "RANKED")).isEqualTo(2.0);
        assertThat(conteo(MatchmakingMetrics.METRIC_PARTIDAS_CREATED, "ARCADE")).isZero();
        assertThat(conteo(MatchmakingMetrics.METRIC_TICKETS_EXPIRED, "ARCADE")).isEqualTo(1.0);
        assertThat(conteo(MatchmakingMetrics.METRIC_TICKETS_EXPIRED, "RANKED")).isZero();
    }

    @Test
    void registraLaDuracionDelCicloComoTimer() {
        metrics.registrarDuracionMs(250L);

        Timer timer = registry.find(MatchmakingMetrics.METRIC_CYCLE_DURATION).timer();

        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(250.0);
    }

    @Test
    void elGaugeDeTamanoDeColaReflejaElAlmacen() {
        assertThat(gauge("RANKED").value()).isZero();

        store.save(ticket("t-1", "p-1", GameMode.RANKED));

        assertThat(gauge("RANKED").value()).isEqualTo(1.0);
        assertThat(gauge("ARCADE").value()).isZero();
    }

    @Test
    void registrarTamanoColaEsIdempotente() {
        metrics.registrarTamanoCola();

        assertThat(registry.find(MatchmakingMetrics.METRIC_QUEUE_SIZE).gauges())
                .hasSize(GameMode.values().length);
    }

    private double conteo(String nombre, String modo) {
        return registry.find(nombre).tag("mode", modo).counter().count();
    }

    private Gauge gauge(String modo) {
        return registry.find(MatchmakingMetrics.METRIC_QUEUE_SIZE).tag("mode", modo).gauge();
    }

    private static Partida partida(GameMode modo, String id) {
        List<Jugador> equipoA = new ArrayList<>();
        List<Jugador> equipoB = new ArrayList<>();
        for (int i = 1; i <= Partida.TAMANO_PARTIDA; i++) {
            Jugador jugador = new Jugador(new PlayerId(id + "-p" + i), 1500);
            (i <= Partida.TAMANO_EQUIPO ? equipoA : equipoB).add(jugador);
        }
        return new Partida(new PartidaId(id), modo, "Bunker", "sa-east", equipoA, equipoB,
                128, 2400, new ReglasAntiCheat(true),
                new ServerInfo("gs-1", "10.0.3.1", 27015, "token-test"), AHORA);
    }

    private static Ticket ticket(String id, String jugador, GameMode modo) {
        return new Ticket(new TicketId(id),
                new Party(new PartyId("party-" + id), List.of(new PlayerId(jugador))),
                modo, "sa-east", 38, AHORA);
    }
}