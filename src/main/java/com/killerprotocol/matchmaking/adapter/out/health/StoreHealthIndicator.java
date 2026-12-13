package com.killerprotocol.matchmaking.adapter.out.health;

import com.killerprotocol.matchmaking.application.port.out.StoreHealth;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("matchmakingStore")
public class StoreHealthIndicator implements HealthIndicator {

    private final StoreHealth store;

    public StoreHealthIndicator(StoreHealth store) {
        this.store = store;
    }

    @Override
    public Health health() {
        return store.disponible()
                ? Health.up().withDetail("store", "disponible").build()
                : Health.down().withDetail("store", "no disponible").build();
    }
}