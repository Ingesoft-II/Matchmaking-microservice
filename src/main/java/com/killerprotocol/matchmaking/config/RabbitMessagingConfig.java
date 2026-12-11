package com.killerprotocol.matchmaking.config;

import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "matchmaking.events.broker", havingValue = "rabbit")
public class RabbitMessagingConfig {

    public static final String COLA_PARTIDA_FINALIZADA = "matchmaking.partida.finalizada";
    public static final String DLQ_PARTIDA_FINALIZADA = "matchmaking.partida.finalizada.dlq";

    @Bean
    public TopicExchange exchangeMatchmaking() {
        return new TopicExchange(RabbitBrokerClient.EXCHANGE_MATCHMAKING, true, false);
    }

    @Bean
    public TopicExchange exchangeGamesim() {
        return new TopicExchange(RabbitBrokerClient.EXCHANGE_GAMESIM, true, false);
    }

    @Bean
    public Queue colaPartidaFinalizada() {
        return new Queue(COLA_PARTIDA_FINALIZADA, true);
    }

    @Bean
    public Queue dlqPartidaFinalizada() {
        return new Queue(DLQ_PARTIDA_FINALIZADA, true);
    }

    @Bean
    public Binding bindingPartidaFinalizada() {
        return BindingBuilder.bind(colaPartidaFinalizada())
                .to(exchangeGamesim())
                .with("partida.finalizada");
    }

    @Bean
    public Binding bindingDlqPartidaFinalizada() {
        return BindingBuilder.bind(dlqPartidaFinalizada())
                .to(exchangeGamesim())
                .with("partida.finalizada.dlq");
    }

    @Bean
    public Jackson2JsonMessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(converter);
        return template;
    }
}