package com.killerprotocol.matchmaking.adapter.out.broker;

import java.time.Duration;
import java.time.Instant;

public interface BrokerClient {

    void publish(String routingKey, String body);

    default void retryPublish(String routingKey, String body, Duration backoff) {
        try {
            Thread.sleep(backoff.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        publish(routingKey, body);
    }

    default Instant expiredAt(Instant now, Duration window) {
        return now.plus(window);
    }
}