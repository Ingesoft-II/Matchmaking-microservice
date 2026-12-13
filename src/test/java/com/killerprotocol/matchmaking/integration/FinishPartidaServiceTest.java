package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.application.service.FindMatchService;
import com.killerprotocol.matchmaking.application.service.FinishPartidaService;
import com.killerprotocol.matchmaking.domain.exception.JugadorOcupadoException;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FinishPartidaServiceTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    private InMemoryMatchmakingStore store;
    private FinishPartidaService service;

    @BeforeEach
    void inicializar() {
        store = new InMemoryMatchmakingStore();
        service = new FinishPartidaService(store);
    }

    @Test
    void trasFinalizarElJugadorQuedaLibre() {
        List<Ticket> tickets = emparejarDiezJugadores();
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isPresent();

        service.onPartidaFinalizada(new PartidaId("partida-x"), jugadoresDe(tickets));

        for (int i = 1; i <= 10; i++) {
            assertThat(store.findActiveMatch(new PlayerId("p-" + i)))
                    .as("El jugador p-%d queda libre tras partida.finalizada", i)
                    .isEmpty();
        }
    }

    @Test
    void trasFinalizarElJugadorPuedeVolverAEncolarSinConflicto() {
        List<Ticket> tickets = emparejarDiezJugadores();
        FindMatchService findMatch = new FindMatchService(store, ratingFijo(1000));
        Party party = new Party(new PartyId("party-nuevo"), List.of(new PlayerId("p-1")));

        assertThatThrownBy(() -> findMatch.findMatch(new PlayerId("p-1"), party,
                GameMode.ARCADE, "sa-east", 40))
                .isInstanceOf(JugadorOcupadoException.class);

        service.onPartidaFinalizada(new PartidaId("partida-x"), jugadoresDe(tickets));

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isEmpty();

        Ticket nuevo = findMatch.findMatch(new PlayerId("p-1"), party, GameMode.ARCADE, "sa-east", 40);

        assertThat(nuevo.estado().name()).isEqualTo("WAITING");
        assertThat(store.findActiveTicketOf(new PlayerId("p-1")))
                .isPresent()
                .get()
                .extracting(t -> t.id().value())
                .isEqualTo(nuevo.id().value());
    }

    @Test
    void llamarDosVecesEsInocuo() {
        List<Ticket> tickets = emparejarDiezJugadores();
        List<PlayerId> jugadores = jugadoresDe(tickets);

        service.onPartidaFinalizada(new PartidaId("partida-x"), jugadores);
        service.onPartidaFinalizada(new PartidaId("partida-x"), jugadores);

        for (int i = 1; i <= 10; i++) {
            assertThat(store.findActiveMatch(new PlayerId("p-" + i)))
                    .as("El jugador p-%d sigue libre tras la segunda llamada", i)
                    .isEmpty();
        }
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    void unaPartidaAjenaNoLiberaAlJugadorDeOtraPartida() {
        List<Ticket> tickets = emparejarDiezJugadores();

        service.onPartidaFinalizada(new PartidaId("otra-partida"), jugadoresDe(tickets));

        assertThat(store.findActiveMatch(new PlayerId("p-1")))
                .as("No se libera una partida que no es la notificada")
                .isPresent();
    }

    @Test
    void dosHilosLiberandoAlMismoJugadorNoFallanNiLiberanDosVeces() throws Exception {
        List<Ticket> tickets = emparejarDiezJugadores();
        List<PlayerId> jugadores = List.of(new PlayerId("p-1"), new PlayerId("p-2"));
        CountDownLatch largada = new CountDownLatch(1);
        ExecutorService ejecutor = Executors.newFixedThreadPool(2);
        try {
            List<java.util.concurrent.Future<?>> futuros = new ArrayList<>();
            for (int hilo = 0; hilo < 2; hilo++) {
                futuros.add(ejecutor.submit(() -> {
                    try {
                        largada.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                    service.onPartidaFinalizada(new PartidaId("partida-x"), jugadores);
                    return null;
                }));
            }
            largada.countDown();
            for (var futuro : futuros) {
                futuro.get(5, TimeUnit.SECONDS);
            }
        } finally {
            ejecutor.shutdownNow();
        }

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveMatch(new PlayerId("p-2"))).isEmpty();
    }

    // -- validación en la frontera de datos -----------------------------------

    @Test
    void partidaIdNuloLanzaExcepcion() {
        assertThatThrownBy(() -> service.onPartidaFinalizada(null, List.of(new PlayerId("p-1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("identificador");
    }

    @Test
    void listaDeJugadoresVaciaLanzaExcepcion() {
        assertThatThrownBy(() -> service.onPartidaFinalizada(new PartidaId("partida-x"), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("al menos un jugador");
    }

    @Test
    void listaDeJugadoresNulaLanzaExcepcion() {
        assertThatThrownBy(() -> service.onPartidaFinalizada(new PartidaId("partida-x"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("al menos un jugador");
    }

    @Test
    void jugadorConIdentificadorVacioEsRechazadoPorElDominio() {
        assertThatThrownBy(() -> new PlayerId(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("identificador del jugador");
    }

    @Test
    void entradaMalformadaNoLiberaANadie() {
        List<Ticket> tickets = emparejarDiezJugadores();

        assertThatThrownBy(() -> service.onPartidaFinalizada(new PartidaId("partida-x"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(store.findActiveMatch(new PlayerId("p-1")))
                .as("Un evento malformado no deja a los jugadores en un estado inconsistente")
                .isPresent();
    }

    // -- utilidades -----------------------------------------------------------

    private List<Ticket> emparejarDiezJugadores() {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            Ticket ticket = new Ticket(new TicketId("t-" + i),
                    new Party(new PartyId("party-" + i), List.of(new PlayerId("p-" + i))),
                    GameMode.ARCADE, "sa-east", 30, AHORA);
            store.save(ticket);
            tickets.add(ticket);
        }
        assertThat(store.commitMatch(partida(), tickets)).isTrue();
        return tickets;
    }

    private List<PlayerId> jugadoresDe(List<Ticket> tickets) {
        return tickets.stream()
                .flatMap(t -> t.party().members().stream())
                .toList();
    }

    private RatingProvider ratingFijo(int rating) {
        return jugador -> rating;
    }

    private Partida partida() {
        List<Jugador> equipoA = List.of(
                new Jugador(new PlayerId("p-1"), null), new Jugador(new PlayerId("p-2"), null),
                new Jugador(new PlayerId("p-3"), null), new Jugador(new PlayerId("p-4"), null),
                new Jugador(new PlayerId("p-5"), null));
        List<Jugador> equipoB = List.of(
                new Jugador(new PlayerId("p-6"), null), new Jugador(new PlayerId("p-7"), null),
                new Jugador(new PlayerId("p-8"), null), new Jugador(new PlayerId("p-9"), null),
                new Jugador(new PlayerId("p-10"), null));
        return new Partida(new PartidaId("partida-x"), GameMode.ARCADE, "Arena", "sa-east",
                equipoA, equipoB, 128, 900, new ReglasAntiCheat(false),
                new ServerInfo("gs-1", "10.0.3.1", 27015, "token"), AHORA);
    }
}