package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.adapter.out.broker.BrokerClient;
import com.killerprotocol.matchmaking.adapter.out.broker.BrokerPublisher;
import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import com.killerprotocol.matchmaking.config.RabbitMessagingConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "matchmaking.events.broker=rabbit",
        "matchmaking.events.rabbit.publisher-confirms=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@ActiveProfiles("rabbit-wiring")
class RabbitBrokerWiringTest {

    @Autowired
    private RabbitMessagingConfig rabbitConfig;

    @Autowired
    private RabbitBrokerClient rabbitBrokerClient;

    @Autowired
    private BrokerClient brokerClient;

    @Autowired
    private BrokerPublisher eventPublisher;

    @Test
    void elContextoDeclaraLaTopologiaDeRabbitDeB1() {
        TopicExchange exchange = rabbitConfig.exchangeMatchmaking();
        assertThat(exchange.getName()).isEqualTo(RabbitBrokerClient.EXCHANGE_MATCHMAKING);
        assertThat(exchange.isDurable()).isTrue();
        assertThat(exchange.getType()).isEqualTo("topic");

        assertThat(rabbitConfig.colaPartidaFinalizada().getName())
                .isEqualTo("matchmaking.partida.finalizada");
        assertThat(rabbitConfig.dlqPartidaFinalizada().isDurable()).isTrue();

        Binding bindingFinalizada = rabbitConfig.bindingPartidaFinalizada();
        assertThat(bindingFinalizada.getRoutingKey()).isEqualTo("partida.finalizada");

        Binding bindingDlq = rabbitConfig.bindingDlqPartidaFinalizada();
        assertThat(bindingDlq.getRoutingKey()).isEqualTo("matchmaking.partida.finalizada.dlq");
    }

    @Test
    void conBanderaRabbitElBrokerClientEsElRabbit() {
        assertThat(brokerClient).isInstanceOf(RabbitBrokerClient.class);
        assertThat(eventPublisher).isNotNull();
    }
}