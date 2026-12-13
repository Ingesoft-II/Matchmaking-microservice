package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

abstract class MatchmakingStoreContract {

    protected static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    protected MatchmakingStore store;

    protected abstract MatchmakingStore crearStore();

    @BeforeEach
    void inicializar() {
        store = crearStore();
    }

    @Test
    void saveGuardaElTicketYPuedeRecuperarsePorId() {
        Ticket ticket = ticket("t-1", "p-1");

        store.save(ticket);

        assertThat(store.findById(new TicketId("t-1"))).isPresent();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name())
                .isEqualTo("WAITING");
        assertThat(store.findById(new TicketId("inexistente"))).isEmpty();
    }

    @Test
    void saveIncrementaLaVersionParaControlDeConcurrencia() {
        Ticket t1 = ticket("t-1", "p-1");
        Ticket t2 = ticket("t-2", "p-2");
        store.save(t1);
        store.save(t2);
        long versionAntes = store.findById(new TicketId("t-1")).orElseThrow().version();

        boolean commit = store.commitMatch(partida(), List.of(t1, t2));

        assertThat(commit).isTrue();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().version())
                .isEqualTo(versionAntes + 1);
    }

    @Test
    void findWaitingDevuelveSoloTicketsEnEsperaOrdenadosPorAntiguedad() {
        store.save(ticket("t-1", "p-1", AHORA.minusSeconds(10)));
        store.save(ticket("t-2", "p-2", AHORA.minusSeconds(30)));
        store.save(ticket("t-3", "p-3", AHORA.minusSeconds(20)));
        Ticket emparejado = ticket("t-4", "p-4", AHORA.minusSeconds(5));
        emparejado.emparejar(new PartidaId("partida-1"));
        store.save(emparejado);
        Ticket cancelado = ticket("t-5", "p-5", AHORA.minusSeconds(1));
        cancelado.cancelar();
        store.save(cancelado);

        List<Ticket> waiting = store.findWaiting(GameMode.ARCADE);

        assertThat(waiting).extracting(t -> t.id().value())
                .containsExactly("t-2", "t-3", "t-1");
    }

    @Test
    void findWaitingNormalizaLaRegionYNoMezclaModos() {
        store.save(ticket("t-1", "p-1", "sa-east"));
        store.save(ticket("t-2", "p-2", "eu-west"));
        Ticket ranked = new Ticket(new TicketId("t-3"), party("party-3", "p-3"), GameMode.RANKED,
                "sa-east", 30, AHORA);
        store.save(ranked);

        assertThat(store.findWaiting(GameMode.ARCADE, " SA-EAST "))
                .extracting(t -> t.id().value()).containsExactly("t-1");
        assertThat(store.findWaiting(GameMode.ARCADE))
                .extracting(t -> t.id().value()).containsExactly("t-1", "t-2");
        assertThat(store.findWaiting(GameMode.RANKED))
                .extracting(t -> t.id().value()).containsExactly("t-3");
    }

    @Test
    void findActiveTicketOfDetectaTicketsEnEsperaYEmparejadosDelJugador() {
        Ticket esperando = ticket("t-1", "p-1");
        store.save(esperando);
        Ticket emparejado = ticket("t-2", "p-2");
        emparejado.emparejar(new PartidaId("partida-1"));
        store.save(emparejado);
        Ticket cancelado = ticket("t-3", "p-3");
        cancelado.cancelar();
        store.save(cancelado);

        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isPresent();
        assertThat(store.findActiveTicketOf(new PlayerId("p-2"))).isPresent();
        assertThat(store.findActiveTicketOf(new PlayerId("p-3"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-desconocido"))).isEmpty();
    }

    @Test
    void commitMatchExitosoMarcaMatchedYRegistraLaPartida() {
        Ticket t1 = ticket("t-1", "p-1");
        Ticket t2 = ticket("t-2", "p-2");
        store.save(t1);
        store.save(t2);
        Partida partida = partida();

        boolean commit = store.commitMatch(partida, List.of(t1, t2));

        assertThat(commit).isTrue();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name())
                .isEqualTo("MATCHED");
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().partidaId())
                .isEqualTo(new PartidaId("partida-x"));
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isPresent();
    }

    @Test
    void commitMatchFallaSiUnTicketYaNoEstaWaiting() {
        Ticket t1 = ticket("t-1", "p-1");
        Ticket t2 = ticket("t-2", "p-2");
        store.save(t1);
        store.save(t2);
        t2.cancelar();
        store.save(t2);

        boolean commit = store.commitMatch(partida(), List.of(t1, t2));

        assertThat(commit).isFalse();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name())
                .isEqualTo("WAITING");
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
    }

    @Test
    void commitMatchFallaSiElTicketYaFueRemovidoDelAlmacen() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);

        boolean commit = store.commitMatch(partida(), List.of(t1, ticket("t-desconocido", "p-x")));

        assertThat(commit).isFalse();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name())
                .isEqualTo("WAITING");
    }

    // -- releasePartida --------------------------------------------------

    @Test
    void releasePartidaLiberaAlJugadorParaVolverAEncolar() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isPresent();

        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));

        assertThat(store.findActiveMatch(new PlayerId("p-1")))
                .as("La partida ya no está activa (RF_10)")
                .isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1")))
                .as("El jugador no sigue ocupado: puede volver a hacer cola (B2)")
                .isEmpty();
    }

    @Test
    void releasePartidaEsIdempotente() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();

        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));
        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findById(new TicketId("t-1"))).isEmpty();
    }

    @Test
    void releasePartidaDeUnaPartidaInexistenteEsInocuaYNoRompeElAlmacen() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();

        store.releasePartida(new PartidaId("partida-que-no-existe"), List.of(new PlayerId("p-1")));

        assertThat(store.findById(new TicketId("t-1"))).isPresent();
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    void releasePartidaConJugadoresVaciosNoLanzaExcepcion() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();

        store.releasePartida(new PartidaId("partida-x"), List.of());

        assertThat(store.findById(new TicketId("t-1"))).isPresent();
    }

    @Test
    void releasePartidaPermiteGuardarUnNuevoTicketDelMismoJugador() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();
        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));

        Ticket nuevo = ticket("t-2", "p-1");
        store.save(nuevo);

        assertThat(store.findById(new TicketId("t-2"))).isPresent();
        assertThat(store.findWaiting(GameMode.ARCADE))
                .extracting(t -> t.id().value())
                .contains("t-2");
    }

    @Test
    void releasePartidaEsDobleLlamadaSinEfectoAdicionalEnElAlmacen() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        assertThat(store.commitMatch(partida(), List.of(t1))).isTrue();

        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));
        var trasPrimera = snapshot();

        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));
        var trasSegunda = snapshot();

        assertThat(trasSegunda).as("La segunda llamada no modifica nada (idempotencia)")
                .isEqualTo(trasPrimera);
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findById(new TicketId("t-1"))).isEmpty();
    }

    private record Snapshot(boolean partidaActivaP1, boolean ticketActivoP1, boolean ticketT1) {
    }

    private Snapshot snapshot() {
        return new Snapshot(
                store.findActiveMatch(new PlayerId("p-1")).isPresent(),
                store.findActiveTicketOf(new PlayerId("p-1")).isPresent(),
                store.findById(new TicketId("t-1")).isPresent());
    }

    // -- utilidades -----------------------------------------------------------

    protected Ticket ticket(String id, String jugador) {
        return ticket(id, jugador, AHORA);
    }

    protected Ticket ticket(String id, String jugador, Instant creada) {
        return ticket(id, jugador, "sa-east", creada);
    }

    protected Ticket ticket(String id, String jugador, String region) {
        return ticket(id, jugador, region, AHORA);
    }

    protected Ticket ticket(String id, String jugador, String region, Instant creada) {
        return new Ticket(new TicketId(id), party("party-" + id, jugador), GameMode.ARCADE,
                region, 30, creada);
    }

    protected Party party(String id, String jugador) {
        return new Party(new PartyId(id), List.of(new PlayerId(jugador)));
    }

    protected Partida partida() {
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