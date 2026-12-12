package com.killerprotocol.matchmaking.adapter.out.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;

class StoreHealthIndicatorTest {

    @Test
    void informaUpCuandoElAlmacenResponde() {
        var health = new StoreHealthIndicator(() -> true).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("store", "disponible");
    }

    @Test
    void informaDownCuandoElAlmacenNoResponde() {
        var health = new StoreHealthIndicator(() -> false).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("store", "no disponible");
    }
}