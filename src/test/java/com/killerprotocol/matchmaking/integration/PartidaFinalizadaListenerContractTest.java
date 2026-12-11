package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener.PartidaFinalizadaEvent;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.service.FinishPartidaService;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PartidaFinalizadaListenerContractTest {

    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private InMemoryMatchmakingStore store;
    private PartidaFinalizadaListener listener;

    @BeforeEach
    void inicializar() {
        store = new InMemoryMatchmakingStore();
        listener = new PartidaFinalizadaListener(new FinishPartidaService(store));
    }

    @Test
    void consumeLaFixtureYLiberaAlosDiezJugadores() throws Exception {
        PartidaFinalizadaEvent evento = leerFixture();

        listener.onMessage(evento);

        List<PlayerId> jugadores = List.of(
                new PlayerId("p-1"), new PlayerId("p-2"), new PlayerId("p-3"),
                new PlayerId("p-4"), new PlayerId("p-5"), new PlayerId("p-6"),
                new PlayerId("p-7"), new PlayerId("p-8"), new PlayerId("p-9"),
                new PlayerId("p-10"));
        for (PlayerId jugador : jugadores) {
            assertThat(store.findActiveMatch(jugador))
                    .as("El jugador %s queda libre tras partida.finalizada", jugador.value())
                    .isEmpty();
        }
    }

    @Test
    void eventoRepetidoMismoEventIdEsNoOp() throws Exception {
        PartidaFinalizadaEvent evento = leerFixture();

        listener.onMessage(evento);
        listener.onMessage(evento);

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
    }

    @Test
    void eventoSinEventIdSeDescartaSinFallar() {
        PartidaFinalizadaEvent evento = new PartidaFinalizadaEvent(
                null, Instant.now(), 1, "m-77", "RANKED", "Bunker", "sa-east", List.of(), List.of());

        listener.onMessage(evento);

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
    }

    private PartidaFinalizadaEvent leerFixture() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("contract/partida.finalizada.example.json")) {
            assertThat(is).isNotNull();
            return json.readValue(is, PartidaFinalizadaEvent.class);
        }
    }

    // -- utilidades -----------------------------------------------------------

    private Partida partida() {
        List<Jugador> equipoA = List.of(
                new Jugador(new PlayerId("p-1"), 1510), new Jugador(new PlayerId("p-2"), 1500),
                new Jugador(new PlayerId("p-3"), 1490), new Jugador(new PlayerId("p-4"), 1480),
                new Jugador(new PlayerId("p-5"), 1470));
        List<Jugador> equipoB = List.of(
                new Jugador(new PlayerId("p-6"), 1498), new Jugador(new PlayerId("p-7"), 1488),
                new Jugador(new PlayerId("p-8"), 1478), new Jugador(new PlayerId("p-9"), 1468),
                new Jugador(new PlayerId("p-10"), 1458));
        return new Partida(new PartidaId("m-77"), GameMode.RANKED, "Bunker", "sa-east",
                equipoA, equipoB, 128, 2400, new ReglasAntiCheat(true),
                new ServerInfo("gs-12", "10.0.3.12", 27015, "token"), Instant.now());
    }
}