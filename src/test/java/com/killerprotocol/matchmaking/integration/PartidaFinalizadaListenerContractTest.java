package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener.PartidaFinalizadaEvent;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener.PlayerEntry;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.application.service.FinishPartidaService;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PartidaFinalizadaListenerContractTest {

    private static final Instant AHORA = Instant.parse("2026-11-25T19:10:00Z");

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
    void consumeLaFixtureYLiberaAlosJugadores() throws Exception {
        crearPartidaFixture();

        listener.onMessage(leerFixture());

        assertThat(store.findActiveMatch(new PlayerId("p-1")))
                .as("El jugador de teamA queda libre tras partida.finalizada")
                .isEmpty();
        assertThat(store.findActiveMatch(new PlayerId("p-6")))
                .as("El jugador de teamB queda libre tras partida.finalizada")
                .isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-6"))).isEmpty();
    }

    @Test
    void consumeUnEventoCompleto5v5YLiberaAlosDiezJugadores() {
        List<Ticket> tickets = crearPartidaDiezJugadores(new PartidaId("m-77"));
        List<PlayerId> jugadores = jugadoresDe(tickets);

        listener.onMessage(eventoCompletoDiezJugadores("e-3"));

        for (PlayerId jugador : jugadores) {
            assertThat(store.findActiveMatch(jugador))
                    .as("El jugador %s queda libre tras partida.finalizada", jugador.value())
                    .isEmpty();
            assertThat(store.findActiveTicketOf(jugador))
                    .as("El jugador %s puede volver a hacer cola", jugador.value())
                    .isEmpty();
        }
    }

    @Test
    void eventoRepetidoMismoEventIdEsNoOp() {
        FinishPartidaUseCase finish = mock(FinishPartidaUseCase.class);
        PartidaFinalizadaListener idempotente = new PartidaFinalizadaListener(finish);

        idempotente.onMessage(eventoCompletoDiezJugadores("e-3"));
        idempotente.onMessage(eventoCompletoDiezJugadores("e-3"));

        verify(finish, times(1)).onPartidaFinalizada(any(PartidaId.class), anyList());
    }

    @Test
    void eventoMalformadoNoConsumeLaIdempotencia() throws Exception {
        FinishPartidaUseCase finish = mock(FinishPartidaUseCase.class);
        PartidaFinalizadaListener listenerValidante = new PartidaFinalizadaListener(finish);

        assertThatThrownBy(() -> listenerValidante.onMessage(eventoSinPartidaId("e-9")))
                .isInstanceOf(IllegalArgumentException.class);

        listenerValidante.onMessage(leerFixture());

        verify(finish, times(1)).onPartidaFinalizada(any(PartidaId.class), anyList());
    }

    @Test
    void eventoNuloOSinEventIdSeDescartaSinFallar() {
        listener.onMessage(null);
        listener.onMessage(new PartidaFinalizadaEvent(
                null, Instant.now(), 1, "m-77", "RANKED", "Bunker", "sa-east",
                List.of(new PlayerEntry("p-1")), List.of(new PlayerEntry("p-6"))));

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
    }

    // -- utilidades -----------------------------------------------------------

    private PartidaFinalizadaEvent leerFixture() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("contract/partida.finalizada.example.json")) {
            assertThat(is).isNotNull();
            return json.readValue(is, PartidaFinalizadaEvent.class);
        }
    }

    private void crearPartidaFixture() {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            Ticket ticket = new Ticket(new TicketId("t-" + i),
                    new Party(new PartyId("party-" + i), List.of(new PlayerId("p-" + i))),
                    GameMode.RANKED, "sa-east", 30, AHORA);
            store.save(ticket);
            tickets.add(ticket);
        }
        assertThat(store.commitMatch(partidaFixture(), tickets))
                .as("La partida de la fixture debe quedar emparejada para poder liberarla")
                .isTrue();
    }

    private List<Ticket> crearPartidaDiezJugadores(PartidaId partidaId) {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            Ticket ticket = new Ticket(new TicketId("t-" + i),
                    new Party(new PartyId("party-" + i), List.of(new PlayerId("p-" + i))),
                    GameMode.ARCADE, "sa-east", 30, AHORA);
            store.save(ticket);
            tickets.add(ticket);
        }
        List<Jugador> equipoA = List.of(
                new Jugador(new PlayerId("p-1"), null), new Jugador(new PlayerId("p-2"), null),
                new Jugador(new PlayerId("p-3"), null), new Jugador(new PlayerId("p-4"), null),
                new Jugador(new PlayerId("p-5"), null));
        List<Jugador> equipoB = List.of(
                new Jugador(new PlayerId("p-6"), null), new Jugador(new PlayerId("p-7"), null),
                new Jugador(new PlayerId("p-8"), null), new Jugador(new PlayerId("p-9"), null),
                new Jugador(new PlayerId("p-10"), null));
        Partida partida = new Partida(partidaId, GameMode.ARCADE, "Arena", "sa-east",
                equipoA, equipoB, 128, 900, new ReglasAntiCheat(false),
                new ServerInfo("gs-1", "10.0.3.1", 27015, "token"), AHORA);
        assertThat(store.commitMatch(partida, tickets)).isTrue();
        return tickets;
    }

    private PartidaFinalizadaEvent eventoCompletoDiezJugadores(String eventId) {
        List<PlayerEntry> equipoA = List.of(
                new PlayerEntry("p-1"), new PlayerEntry("p-2"), new PlayerEntry("p-3"),
                new PlayerEntry("p-4"), new PlayerEntry("p-5"));
        List<PlayerEntry> equipoB = List.of(
                new PlayerEntry("p-6"), new PlayerEntry("p-7"), new PlayerEntry("p-8"),
                new PlayerEntry("p-9"), new PlayerEntry("p-10"));
        return new PartidaFinalizadaEvent(eventId, Instant.now(), 1, "m-77", "RANKED", "Bunker",
                "sa-east", equipoA, equipoB);
    }

    private PartidaFinalizadaEvent eventoSinPartidaId(String eventId) {
        return new PartidaFinalizadaEvent(eventId, Instant.now(), 1, null, "RANKED", "Bunker",
                "sa-east", List.of(new PlayerEntry("p-1")), List.of(new PlayerEntry("p-6")));
    }

    private Partida partidaFixture() {
        List<Jugador> equipoA = List.of(
                new Jugador(new PlayerId("p-1"), null), new Jugador(new PlayerId("p-2"), null),
                new Jugador(new PlayerId("p-3"), null), new Jugador(new PlayerId("p-4"), null),
                new Jugador(new PlayerId("p-5"), null));
        List<Jugador> equipoB = List.of(
                new Jugador(new PlayerId("p-6"), null), new Jugador(new PlayerId("p-7"), null),
                new Jugador(new PlayerId("p-8"), null), new Jugador(new PlayerId("p-9"), null),
                new Jugador(new PlayerId("p-10"), null));
        return new Partida(new PartidaId("m-77"), GameMode.RANKED, "Bunker", "sa-east",
                equipoA, equipoB, 128, 2400, new ReglasAntiCheat(true),
                new ServerInfo("gs-12", "10.0.3.12", 27015, "token"), AHORA);
    }

    private List<PlayerId> jugadoresDe(List<Ticket> tickets) {
        return tickets.stream()
                .flatMap(t -> t.party().members().stream())
                .toList();
    }
}