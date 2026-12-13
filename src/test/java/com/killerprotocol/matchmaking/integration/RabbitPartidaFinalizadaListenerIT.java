package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener;
import com.killerprotocol.matchmaking.adapter.in.messaging.PartidaFinalizadaListener.PartidaFinalizadaEvent;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.application.service.FinishPartidaService;
import com.killerprotocol.matchmaking.config.RabbitMessagingConfig;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RabbitPartidaFinalizadaListenerIT {

    private static final Instant AHORA = Instant.parse("2026-11-25T19:10:00Z");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3-management-alpine");

    private static CachingConnectionFactory connectionFactory;

    private AmqpAdmin admin;
    private RabbitTemplate template;
    private Jackson2JsonMessageConverter converter;
    private InMemoryMatchmakingStore store;
    private AtomicInteger entregas;

    @BeforeEach
    void inicializar() {
        connectionFactory = new CachingConnectionFactory(
                RABBIT.getHost(), RABBIT.getFirstMappedPort());
        template = new RabbitTemplate(connectionFactory);
        admin = new RabbitAdmin(connectionFactory);
        converter = new Jackson2JsonMessageConverter();
        template.setMessageConverter(converter);

        store = new InMemoryMatchmakingStore();
        entregas = new AtomicInteger();
        declaraTopologia();
    }

    @AfterAll
    static void cerrarInfraestructura() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void laFixtureLlegaPorElExchangeDeGameSimYLiberaAlosJugadores() {
        PartidaFinalizadaListener listener = new PartidaFinalizadaListener(cuentaLlamadas());
        crearPartidaDiezJugadores();

        template.send(RabbitBrokerClient.EXCHANGE_GAMESIM, "partida.finalizada",
                mensajeFixture());

        esperarHasta(() -> {
            listener.escuchar(leerEventoDeLaCola());
            return store.findActiveMatch(new PlayerId("p-1")).isEmpty()
                    && store.findActiveMatch(new PlayerId("p-6")).isEmpty();
        });
        assertThat(entregas.get()).isEqualTo(1);
    }

    @Test
    void unEventoRepetidoNoVuelveALiberar() {
        PartidaFinalizadaListener listener = new PartidaFinalizadaListener(cuentaLlamadas());
        crearPartidaDiezJugadores();

        template.send(RabbitBrokerClient.EXCHANGE_GAMESIM, "partida.finalizada", mensajeFixture());
        template.send(RabbitBrokerClient.EXCHANGE_GAMESIM, "partida.finalizada", mensajeFixture());

        esperarHasta(() -> {
            listener.escuchar(leerEventoDeLaCola());
            return store.findActiveMatch(new PlayerId("p-1")).isEmpty();
        });
        esperarHasta(() -> recibirDeLaCola() == null);
        assertThat(entregas.get())
                .as("Un evento repetido no vuelve a liberar (idempotencia por eventId)")
                .isEqualTo(1);
    }

    // -- utilidades -----------------------------------------------------------

    private FinishPartidaUseCase cuentaLlamadas() {
        FinishPartidaUseCase delegate = new FinishPartidaService(store);
        return (partidaId, jugadores) -> {
            entregas.incrementAndGet();
            delegate.onPartidaFinalizada(partidaId, jugadores);
        };
    }

    private void declaraTopologia() {
        TopicExchange gamesim = new TopicExchange(RabbitBrokerClient.EXCHANGE_GAMESIM, true, false);
        DirectExchange dlqExchange = new DirectExchange(RabbitMessagingConfig.EXCHANGE_DLQ, true, false);
        Queue cola = new Queue(RabbitMessagingConfig.COLA_PARTIDA_FINALIZADA, true);
        Queue dlq = new Queue(RabbitMessagingConfig.DLQ_PARTIDA_FINALIZADA, true);
        admin.declareExchange(gamesim);
        admin.declareExchange(dlqExchange);
        admin.declareQueue(cola);
        admin.declareQueue(dlq);
        admin.declareBinding(BindingBuilder.bind(cola).to(gamesim).with("partida.finalizada"));
        admin.declareBinding(BindingBuilder.bind(dlq).to(dlqExchange)
                .with(RabbitMessagingConfig.DLQ_PARTIDA_FINALIZADA));
    }

    private Message mensajeFixture() {
        byte[] cuerpo = leerFixtureJson().getBytes(StandardCharsets.UTF_8);
        Message mensaje = new Message(cuerpo, new org.springframework.amqp.core.MessageProperties());
        mensaje.getMessageProperties().setContentType("application/json");
        return mensaje;
    }

    private Message recibirDeLaCola() {
        return template.receive(RabbitMessagingConfig.COLA_PARTIDA_FINALIZADA);
    }

    private PartidaFinalizadaEvent leerEventoDeLaCola() {
        Message mensaje = recibirDeLaCola();
        if (mensaje == null) {
            throw new IllegalStateException("No hay mensaje en la cola de consumo");
        }
        ObjectMapper json = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        try {
            return json.readValue(mensaje.getBody(), PartidaFinalizadaEvent.class);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo desserializar el evento de la cola", e);
        }
    }

    private void esperarHasta(BooleanSupplier condicion) {
        long limite = System.currentTimeMillis() + Duration.ofSeconds(20).toMillis();
        while (System.currentTimeMillis() < limite) {
            if (condicion.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new IllegalStateException("La condición de la prueba no se cumplió a tiempo");
    }

    private void crearPartidaDiezJugadores() {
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
        Partida partida = new Partida(new PartidaId("m-77"), GameMode.ARCADE, "Arena", "sa-east",
                equipoA, equipoB, 128, 900, new ReglasAntiCheat(false),
                new ServerInfo("gs-1", "10.0.3.1", 27015, "token"), AHORA);
        assertThat(store.commitMatch(partida, tickets)).isTrue();
    }

    private String leerFixtureJson() {
        ObjectMapper json = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("contract/partida.finalizada.example.json")) {
            assertThat(is).isNotNull();
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo leer la fixture de contrato", e);
        }
    }
}