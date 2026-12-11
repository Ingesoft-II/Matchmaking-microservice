package com.killerprotocol.matchmaking.adapter.out.rabbit;

import com.killerprotocol.matchmaking.adapter.out.broker.BrokerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "matchmaking.events.broker", havingValue = "rabbit")
public class RabbitBrokerClient implements BrokerClient {

    public static final String EXCHANGE_MATCHMAKING = "killer.matchmaking";
    public static final String EXCHANGE_GAMESIM = "killer.gameserver";

    private static final Logger log = LoggerFactory.getLogger(RabbitBrokerClient.class);

    private final RabbitTemplate template;
    private final boolean confirmaciones;

    public RabbitBrokerClient(
            RabbitTemplate template,
            @Value("${matchmaking.events.rabbit.publisher-confirms:false}") boolean confirmaciones) {
        this.template = template;
        this.confirmaciones = confirmaciones;
    }

    public TopicExchange exchangeMatchmaking() {
        return new TopicExchange(EXCHANGE_MATCHMAKING, true, false);
    }

    public TopicExchange exchangeGamesim() {
        return new TopicExchange(EXCHANGE_GAMESIM, true, false);
    }

    public Queue colaDurable(String routingKey) {
        return new Queue("matchmaking." + routingKey, true);
    }

    public Queue dlq(String routingKey) {
        return new Queue("matchmaking." + routingKey + ".dlq", true);
    }

    public Binding enlaceMatchmaking(String routingKey) {
        return BindingBuilder.bind(colaDurable(routingKey)).to(exchangeMatchmaking()).with(routingKey);
    }

    public Binding enlaceGamesim(String routingKey) {
        return BindingBuilder.bind(colaDurable(routingKey)).to(exchangeGamesim()).with(routingKey);
    }

    public Binding enlaceDlq(String routingKey) {
        return BindingBuilder.bind(dlq(routingKey)).to(exchangeMatchmaking()).with(routingKey + ".dlq");
    }

    @Override
    public void publish(String routingKey, String body) {
        log.debug("Publicando en {} (confirmaciones={})", routingKey, confirmaciones);
        template.convertAndSend(EXCHANGE_MATCHMAKING, routingKey, body);
    }
}