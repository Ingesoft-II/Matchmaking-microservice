package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.adapter.out.redis.RedisStore;
import com.killerprotocol.matchmaking.adapter.out.redis.SpringRedisClient;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RedisStoreIT {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    private RedisStore store;

    @BeforeAll
    static void infraestructura() {
        RedisStandaloneConfiguration configuracion = new RedisStandaloneConfiguration(
                REDIS.getHost(), REDIS.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(configuracion);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @BeforeEach
    void inicializar() {
        redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
        ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new RedisStore(new SpringRedisClient(redisTemplate), json, 300, 3);
    }

    @Test
    void saveGuardaElTicketYPuedeRecuperarsePorId() {
        Ticket ticket = ticket("t-1", "p-1");

        store.save(ticket);

        assertThat(store.findById(new TicketId("t-1"))).isPresent();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name()).isEqualTo("WAITING");
        assertThat(store.findById(new TicketId("inexistente"))).isEmpty();
    }

    @Test
    void findWaitingDevuelveSoloTicketsEnEsperaOrdenadosPorAntiguedad() {
        store.save(ticket("t-1", "p-1", AHORA.minusSeconds(10)));
        store.save(ticket("t-2", "p-2", AHORA.minusSeconds(30)));
        store.save(ticket("t-3", "p-3", AHORA.minusSeconds(20)));
        Ticket emparejado = ticket("t-4", "p-4", AHORA.minusSeconds(5));
        emparejado.emparejar(new PartidaId("partida-1"));
        store.save(emparejado);

        List<Ticket> waiting = store.findWaiting(GameMode.ARCADE);

        assertThat(waiting).extracting(t -> t.id().value()).containsExactly("t-2", "t-3", "t-1");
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
    void commitMatchExitosoMarcaMatchedYRegistraLaPartida() {
        Ticket t1 = ticket("t-1", "p-1");
        Ticket t2 = ticket("t-2", "p-2");
        store.save(t1);
        store.save(t2);

        boolean commit = store.commitMatch(partida(), List.of(t1, t2));

        assertThat(commit).isTrue();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name()).isEqualTo("MATCHED");
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().partidaId())
                .isEqualTo(new PartidaId("partida-x"));
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isPresent();
        assertThat(store.findActiveMatch(new PlayerId("p-2"))).isPresent();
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
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name()).isEqualTo("WAITING");
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
    }

    @Test
    void commitMatchFallaSiElTicketYaFueRemovidoDelAlmacen() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);

        boolean commit = store.commitMatch(partida(), List.of(t1, ticket("t-desconocido", "p-x")));

        assertThat(commit).isFalse();
        assertThat(store.findById(new TicketId("t-1")).orElseThrow().estado().name()).isEqualTo("WAITING");
    }

    @Test
    void dosHilosNoEmparejanElMismoTicket() throws Exception {
        List<Ticket> tickets = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            Ticket ticket = ticket("t-" + i, "p-" + i);
            store.save(ticket);
            tickets.add(ticket);
        }

        AtomicInteger commitsGanados = new AtomicInteger();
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
                    return store.commitMatch(partida(), tickets) ? 1 : 0;
                }));
            }
            largada.countDown();
            for (var futuro : futuros) {
                commitsGanados.addAndGet((Integer) futuro.get(10, TimeUnit.SECONDS));
            }
        } finally {
            ejecutor.shutdownNow();
        }

        assertThat(commitsGanados.get()).as("exactamente un hilo debe emparejar el grupo").isEqualTo(1);
        for (Ticket ticket : tickets) {
            assertThat(store.findById(ticket.id()).orElseThrow().estado().name()).isEqualTo("MATCHED");
        }
        assertThat(store.findWaiting(GameMode.ARCADE)).isEmpty();
    }

    @Test
    void releasePartidaEsIdempotenteYLiberALosJugadores() {
        Ticket t1 = ticket("t-1", "p-1");
        store.save(t1);
        store.commitMatch(partida(), List.of(t1));
        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isPresent();

        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));
        store.releasePartida(new PartidaId("partida-x"), List.of(new PlayerId("p-1")));

        assertThat(store.findActiveMatch(new PlayerId("p-1"))).isEmpty();
        assertThat(store.findActiveTicketOf(new PlayerId("p-1"))).isEmpty();
        assertThat(store.disponible()).isTrue();
    }

    @Test
    void disponibleReportaEstadoDelAlmacen() {
        assertThat(store.disponible()).isTrue();
    }

    // -- utilidades -----------------------------------------------------------

    private Ticket ticket(String id, String jugador) {
        return ticket(id, jugador, AHORA);
    }

    private Ticket ticket(String id, String jugador, Instant creada) {
        return ticket(id, jugador, "sa-east", creada);
    }

    private Ticket ticket(String id, String jugador, String region) {
        return ticket(id, jugador, region, AHORA);
    }

    private Ticket ticket(String id, String jugador, String region, Instant creada) {
        return new Ticket(new TicketId(id), party("party-" + id, jugador), GameMode.ARCADE,
                region, 30, creada);
    }

    private Party party(String id, String jugador) {
        return new Party(new PartyId(id), List.of(new PlayerId(jugador)));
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