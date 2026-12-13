package com.killerprotocol.matchmaking.config;

import com.killerprotocol.matchmaking.adapter.out.rabbit.RabbitBrokerClient;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.autoconfigure.amqp.RabbitProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;

@Configuration
@ConditionalOnProperty(name = "matchmaking.events.broker", havingValue = "rabbit")
public class RabbitMessagingConfig {

    public static final String COLA_PARTIDA_FINALIZADA = "matchmaking.partida.finalizada";
    public static final String DLQ_PARTIDA_FINALIZADA = "matchmaking.partida.finalizada.dlq";
    public static final String EXCHANGE_DLQ = "killer.matchmaking.dlq";

    private static final double RETRY_MULTIPLIER = 2.0;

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
        return QueueBuilder.durable(COLA_PARTIDA_FINALIZADA)
                .deadLetterExchange(EXCHANGE_DLQ)
                .deadLetterRoutingKey(DLQ_PARTIDA_FINALIZADA)
                .build();
    }

    @Bean
    public Queue dlqPartidaFinalizada() {
        return new Queue(DLQ_PARTIDA_FINALIZADA, true);
    }

    @Bean
    public DirectExchange exchangeDlq() {
        return new DirectExchange(EXCHANGE_DLQ, true, false);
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
                .to(exchangeDlq())
                .with(DLQ_PARTIDA_FINALIZADA);
    }

    @Bean
    public Jackson2JsonMessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    @ConditionalOnProperty(name = "matchmaking.events.rabbit.publisher-confirms", havingValue = "true")
    public CachingConnectionFactory connectionFactory(RabbitProperties rabbitProperties) {
        CachingConnectionFactory factory = new CachingConnectionFactory();
        factory.setHost(rabbitProperties.getHost());
        factory.setPort(rabbitProperties.getPort());
        factory.setUsername(rabbitProperties.getUsername());
        factory.setPassword(rabbitProperties.getPassword());
        factory.setVirtualHost(rabbitProperties.getVirtualHost());
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        return factory;
    }

    @Bean
    @ConditionalOnMissingBean(SimpleRabbitListenerContainerFactory.class)
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            CachingConnectionFactory connectionFactory,
            MatchmakingProperties properties) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setRetryTemplate(retryTemplate(properties));
        factory.setDefaultRequeueRejected(false);
        return factory;
    }

    static RetryTemplate retryTemplate(MatchmakingProperties properties) {
        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(new SimpleRetryPolicy(properties.events().maxAttempts()));
        template.setBackOffPolicy(esperaExponencial(properties));
        return template;
    }

    static ExponentialBackOffPolicy esperaExponencial(MatchmakingProperties properties) {
        ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(properties.eventsInitialBackoff().toMillis());
        backOff.setMultiplier(RETRY_MULTIPLIER);
        return backOff;
    }

    @Bean
    @ConditionalOnMissingBean(AmqpAdmin.class)
    public AmqpAdmin amqpAdmin(CachingConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(CachingConnectionFactory connectionFactory,
                                         Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(converter);
        return template;
    }
}