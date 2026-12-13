package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RabbitBrokerClientIT {

    private static final String RUTING_KEY_PRUEBA = "partida.creada";
    private static final String CUERPO_PRUEBA = "{\"partidaId\":\"partida-it-1\",\"modo\":\"ARCADE\"}";

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3-management-alpine");

    private static CachingConnectionFactory connectionFactory;
    private static AmqpAdmin admin;

    private String colaPrueba;
    private RabbitTemplate template;
    private RabbitBrokerClient broker;

    @BeforeEach
    void inicializar() {
        connectionFactory = new CachingConnectionFactory(
                RABBIT.getHost(), RABBIT.getFirstMappedPort());
        template = new RabbitTemplate(connectionFactory);
        admin = new RabbitAdmin(connectionFactory);
        MatchmakingProperties properties = new MatchmakingProperties(
                8082, "", 2000L,
                new MatchmakingProperties.CycleSettingsProperties(false, 300, 120),
                new MatchmakingProperties.EventsProperties("rabbit", 3, 200L,
                        new MatchmakingProperties.RabbitProperties(true)),
                new MatchmakingProperties.MaxWaitProperties(300, 120),
                "sa-east",
                new MatchmakingProperties.MapsProperties(List.of("Bunker"), List.of("Arena")),
                new MatchmakingProperties.RatingProperties(1000, 60L),
                new MatchmakingProperties.PolicyProperties(
                        new MatchmakingProperties.RankedPolicyProperties(100, 2.0),
                        new MatchmakingProperties.ArcadePolicyProperties(120)),
                3,
                new MatchmakingProperties.ClientsProperties(3, 100L),
                new MatchmakingProperties.LockProperties(true, "matchmaking-cycle",
                        Duration.ofSeconds(10), Duration.ZERO));
        broker = new RabbitBrokerClient(template, properties);
    }

    @AfterAll
    static void cerrarInfraestructura() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void publicaEnElExchangeDeMatchmakingYElMensajeLlegaAlBrokerReal() {
        colaPrueba = "cola-prueba-" + System.nanoTime();
        TopicExchange origen = broker.exchangeMatchmaking();
        Queue cola = new Queue(colaPrueba, true);
        admin.declareExchange(origen);
        admin.declareQueue(cola);
        admin.declareBinding(BindingBuilder.bind(cola).to(origen).with(RUTING_KEY_PRUEBA));

        broker.publish(RUTING_KEY_PRUEBA, CUERPO_PRUEBA);

        JsonNode cuerpo = esperarMensaje();
        assertThat(cuerpo.get("partidaId").asText()).isEqualTo("partida-it-1");
        assertThat(cuerpo.get("modo").asText()).isEqualTo("ARCADE");
    }

    @Test
    void losBindingsDeProduccionSeDeclaranEnElBrokerReal() {
        admin.declareExchange(broker.exchangeMatchmaking());
        admin.declareExchange(broker.exchangeGamesim());
        admin.declareQueue(broker.colaDurable(RUTING_KEY_PRUEBA));
        admin.declareQueue(broker.dlq(RUTING_KEY_PRUEBA));
        admin.declareBinding(broker.enlaceMatchmaking(RUTING_KEY_PRUEBA));
        admin.declareBinding(broker.enlaceGamesim(RUTING_KEY_PRUEBA));
        admin.declareBinding(broker.enlaceDlq(RUTING_KEY_PRUEBA));

        assertThat(admin.getQueueProperties("matchmaking." + RUTING_KEY_PRUEBA)).isNotNull();
    }

    private JsonNode esperarMensaje() {
        ObjectMapper json = new ObjectMapper();
        long limite = System.currentTimeMillis() + Duration.ofSeconds(10).toMillis();
        while (System.currentTimeMillis() < limite) {
            try {
                String texto = (String) template.receiveAndConvert(colaPrueba);
                if (texto != null) {
                    return json.readTree(texto);
                }
            } catch (Exception e) {
                throw new IllegalStateException("Error consumiendo el mensaje de prueba", e);
            }
        }
        throw new IllegalStateException("El mensaje publicado nunca llegó al broker real");
    }
}