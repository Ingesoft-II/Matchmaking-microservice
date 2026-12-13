package com.killerprotocol.matchmaking.adapter.out.broker;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "matchmaking.events.broker", havingValue = "memory", matchIfMissing = true)
public class InMemoryBrokerClient implements BrokerClient {

    public record Message(String routingKey, String body) {
    }

    private final List<Message> mensajes = new CopyOnWriteArrayList<>();

    @Override
    public void publish(String routingKey, String body) {
        mensajes.add(new Message(routingKey, body));
    }

    public List<Message> mensajes() {
        return List.copyOf(mensajes);
    }

    public List<Message> mensajes(String routingKey) {
        return mensajes.stream().filter(m -> m.routingKey().equals(routingKey)).toList();
    }

    public void limpiar() {
        mensajes.clear();
    }
}