package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.broker.BrokerPublisher;
import com.killerprotocol.matchmaking.adapter.out.broker.InMemoryBrokerClient;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.adapter.out.progress.CachedRatingProvider;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("demo")
@org.springframework.test.annotation.DirtiesContext(classMode =
        org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@org.springframework.test.context.TestPropertySource(properties = {
        "spring.task.scheduling.enabled=false",
        "matchmaking.lock.enabled=false",
        "matchmaking.cycle-delay-ms=3600000"
})
class DemoSmokeTest {

    @Autowired
    private FindMatchUseCase findMatch;

    @Autowired
    private RunCycleUseCase runCycle;

    @Autowired
    private InMemoryMatchmakingStore store;

    @Autowired
    private InMemoryBrokerClient broker;

    @Autowired
    private com.killerprotocol.matchmaking.demo.StubServers stubs;

    @Autowired
    private CachedRatingProvider cachedRatings;

    @Autowired
    private RatingProvider ratings;

    @BeforeEach
    void limpiarEstadoEntrePruebas() {
        for (Ticket ticket : store.findAll()) {
            store.releasePartida(ticket.partidaId(), List.copyOf(ticket.party().members()));
        }
        broker.limpiar();
        stubs.reiniciarContadores();
        stubs.limpiarReservas();
        stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
    }

    @Test
    void diezTicketsArcadeFormanUnaPartidaYPublicanPartidaCreada() {
        for (int i = 1; i <= 10; i++) {
            PlayerId jugador = new PlayerId("demo-p-" + i);
            Party party = new Party(new PartyId("demo-party-" + i), List.of(jugador));
            Ticket ticket = findMatch.findMatch(jugador, party, GameMode.ARCADE, "sa-east", 38);
            assertThat(ticket.estado().name()).isEqualTo("WAITING");
        }

        runCycle.runCycle();

        List<Ticket> waiting = store.findWaiting(GameMode.ARCADE);
        assertThat(waiting).isEmpty();

        List<com.killerprotocol.matchmaking.adapter.out.broker.InMemoryBrokerClient.Message> eventos =
                broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA);
        assertThat(eventos).hasSize(1);
        String body = eventos.getFirst().body();
        assertThat(body).contains("\"mode\":\"ARCADE\"");
        assertThat(body).contains("\"region\":\"sa-east\"");
        assertThat(body).contains("\"serverId\"");
        assertThat(body).contains("\"teamA\"");
        assertThat(body).contains("\"teamB\"");

        assertThat(stubs.solicitudesProgreso()).isZero();
        assertThat(stubs.solicitudesOrquestador()).isPositive();
    }

    @Test
    void elCicloSobreviveAProgresoCaido() {
        broker.limpiar();
        stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.SERVER_UNAVAILABLE);
        try {
            for (int i = 1; i <= 10; i++) {
                PlayerId jugador = new PlayerId("demo-caido-p-" + i);
                Party party = new Party(new PartyId("demo-caido-party-" + i), List.of(jugador));
                findMatch.findMatch(jugador, party, GameMode.RANKED, "sa-east", 38);
            }

            runCycle.runCycle();

            assertThat(store.findWaiting(GameMode.RANKED)).hasSize(10);
        } finally {
            stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
        }
    }

    @Test
    void conProgresoCaidoYCachéFriaElCicloNoSeDetieneYLosTicketsQuedanEnEsperaRNF03() {
        stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.SERVER_UNAVAILABLE);
        try {
            for (int i = 1; i <= 10; i++) {
                PlayerId jugador = new PlayerId("demo-fria-p-" + i);
                Party party = new Party(new PartyId("demo-fria-party-" + i), List.of(jugador));
                findMatch.findMatch(jugador, party, GameMode.RANKED, "sa-east", 38);
            }

            assertThat(cachedRatings.tamanioCache()).isZero();

            runCycle.runCycle();

            assertThat(stubs.solicitudesProgreso()).isPositive();
            assertThat(store.findWaiting(GameMode.RANKED)).hasSize(10);
        } finally {
            stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
        }
    }

    @Test
    void elDecoradorEnvuelveAlClienteRealEnElPerfilDemo() {
        assertThat(ratings).isInstanceOf(CachedRatingProvider.class);
    }
}