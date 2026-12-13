package com.killerprotocol.matchmaking.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import com.killerprotocol.matchmaking.support.TestProperties;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.autoconfigure.amqp.RabbitProperties;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;

class RabbitMessagingConfigTest {

    private final RabbitMessagingConfig config = new RabbitMessagingConfig();

    @Test
    void elExchangeDeMatchmakingEsTopicDurable() {
        TopicExchange exchange = config.exchangeMatchmaking();

        assertThat(exchange.getName()).isEqualTo(RabbitBrokerClient.EXCHANGE_MATCHMAKING);
        assertThat(exchange.getName()).isEqualTo("killer.matchmaking");
        assertThat(exchange.isDurable()).isTrue();
        assertThat(exchange.isAutoDelete()).isFalse();
        assertThat(exchange.getType()).isEqualTo("topic");
    }

    @Test
    void elExchangeDeGameSimEsTopicDurable() {
        TopicExchange exchange = config.exchangeGamesim();

        assertThat(exchange.getName()).isEqualTo(RabbitBrokerClient.EXCHANGE_GAMESIM);
        assertThat(exchange.getName()).isEqualTo("killer.gameserver");
        assertThat(exchange.isDurable()).isTrue();
        assertThat(exchange.getType()).isEqualTo("topic");
    }

    @Test
    void laColaDePartidaFinalizadaEsDurable() {
        Queue cola = config.colaPartidaFinalizada();

        assertThat(cola.getName()).isEqualTo("matchmaking.partida.finalizada");
        assertThat(cola.isDurable()).isTrue();
    }

    @Test
    void laDlqEsDurableYSeEnlazaAlExchangeDlq() {
        Queue dlq = config.dlqPartidaFinalizada();
        DirectExchange exchangeDlq = config.exchangeDlq();
        Binding binding = config.bindingDlqPartidaFinalizada();

        assertThat(dlq.getName()).isEqualTo("matchmaking.partida.finalizada.dlq");
        assertThat(dlq.isDurable()).isTrue();
        assertThat(exchangeDlq.getName()).isEqualTo("killer.matchmaking.dlq");
        assertThat(binding.getDestination()).isEqualTo(dlq.getName());
        assertThat(binding.getRoutingKey()).isEqualTo("matchmaking.partida.finalizada.dlq");
    }

    @Test
    void laColaDePartidaFinalizadaDeadLetteraAlExchangeDlq() {
        Queue cola = config.colaPartidaFinalizada();

        assertThat(cola.getArguments())
                .as("Tras agotar los reintentos el mensaje debe llegar a la DLQ (01 §7)")
                .containsEntry("x-dead-letter-exchange", "killer.matchmaking.dlq")
                .containsEntry("x-dead-letter-routing-key", "matchmaking.partida.finalizada.dlq");
    }

    @Test
    void elTemplateDeReintentosUsaEsperaExponencialCreciente() {
        ExponentialBackOffPolicy backOff = RabbitMessagingConfig.esperaExponencial(TestProperties.porDefecto());

        assertThat(backOff.getInitialInterval()).isEqualTo(200L);
        assertThat(backOff.getMultiplier()).isEqualTo(2.0);
    }

    @Test
    void elBindingDePartidaFinalizadaApuntaAlExchangeDeGameSim() {
        Binding binding = config.bindingPartidaFinalizada();

        assertThat(binding.getDestination()).isEqualTo("matchmaking.partida.finalizada");
        assertThat(binding.getRoutingKey()).isEqualTo("partida.finalizada");
    }

    @Test
    void laFactoriaDeConexionesUsaPublisherConfirmsCuandoEstaActivado() {
        RabbitProperties rabbitProperties = new RabbitProperties();
        rabbitProperties.setHost("rabbit");
        rabbitProperties.setPort(5672);
        rabbitProperties.setUsername("guest");
        rabbitProperties.setPassword("guest");
        rabbitProperties.setVirtualHost("/");

        CachingConnectionFactory factory = config.connectionFactory(rabbitProperties);

        assertThat(factory.getHost()).isEqualTo("rabbit");
        assertThat(factory.getPort()).isEqualTo(5672);
        assertThat(factory.getUsername()).isEqualTo("guest");
        assertThat(factory.getVirtualHost()).isEqualTo("/");
        assertThat(factory.isPublisherConfirms()).isTrue();
    }

    @Test
    void laPlantillaRecibeLaFactoriaYElConversorJson() {
        CachingConnectionFactory factory = new CachingConnectionFactory();
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();

        RabbitTemplate template = config.rabbitTemplate(factory, converter);

        assertThat(template.getConnectionFactory()).isSameAs(factory);
        assertThat(template.getMessageConverter()).isSameAs(converter);
    }
}