package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.broker.BrokerPublisher;
import com.killerprotocol.matchmaking.adapter.out.broker.InMemoryBrokerClient;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("demo")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestPropertySource(properties = {
        "spring.task.scheduling.enabled=false",
        "matchmaking.lock.enabled=false",
        "matchmaking.cycle-delay-ms=3600000",
        "stub.progreso.port=0",
        "stub.orquestador.port=0"
})
class OrquestadorCaidoElCicloSigueSinServidorTest {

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

    @BeforeEach
    void limpiarEstadoEntrePruebas() {
        for (Ticket ticket : store.findAll()) {
            store.releasePartida(ticket.partidaId(), List.copyOf(ticket.party().members()));
        }
        broker.limpiar();
        stubs.reiniciarContadores();
        stubs.limpiarReservas();
        stubs.setProgresoStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
        stubs.setOrquestadorStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
    }

    @AfterEach
    void restaurarOrquestador() {
        stubs.setOrquestadorStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);
    }

    @Test
    void conOrquestadorCaidoLosTicketsQuedanEnWaitingYElCicloNoFormaPartida() {
        stubs.setOrquestadorStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.SERVER_UNAVAILABLE);

        crearDiezTickets();
        runCycle.runCycle();

        List<Ticket> waiting = store.findWaiting(GameMode.ARCADE);
        assertThat(waiting).hasSize(10);
        assertThat(waiting).allSatisfy(ticket ->
                assertThat(ticket.estado().name()).isEqualTo("WAITING"));

        assertThat(store.findAll()).noneSatisfy(ticket ->
                assertThat(ticket.estado().name()).isEqualTo("MATCHED"));
        assertThat(broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA)).isEmpty();

        assertThat(stubs.solicitudesOrquestador()).isPositive();
        assertThat(stubs.reservasActivas()).isZero();
    }

    @Test
    void conOrquestadorDisponibleElMismoFlujoFormaLaPartida() {
        stubs.setOrquestadorStatus(com.killerprotocol.matchmaking.demo.StubServers.Status.OK);

        crearDiezTickets();
        runCycle.runCycle();

        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
        assertThat(broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA)).hasSize(1);
        assertThat(stubs.reservasActivas()).isEqualTo(1);
    }

    private void crearDiezTickets() {
        for (int i = 1; i <= 10; i++) {
            PlayerId jugador = new PlayerId("caido-servidor-p-" + i);
            Party party = new Party(new PartyId("caido-servidor-party-" + i), List.of(jugador));
            Ticket ticket = findMatch.findMatch(jugador, party, GameMode.ARCADE, "sa-east", 38);
            assertThat(ticket.estado().name()).isEqualTo("WAITING");
        }
    }
}