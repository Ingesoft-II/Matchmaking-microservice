package com.killerprotocol.matchmaking.adapter.out.observability;

import com.killerprotocol.matchmaking.application.port.out.CycleMetricsCollector;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class MatchmakingMetrics implements CycleMetricsCollector {

    public static final String METRIC_QUEUE_SIZE = "matchmaking.queue.size";
    public static final String METRIC_CYCLE_DURATION = "matchmaking.cycle.duration";
    public static final String METRIC_PARTIDAS_CREATED = "matchmaking.partidas.created";
    public static final String METRIC_TICKETS_EXPIRED = "matchmaking.tickets.expired";

    private final MatchmakingStore store;
    private final MeterRegistry registry;
    private final Map<GameMode, Counter> partidasCreadas = new EnumMap<>(GameMode.class);
    private final Map<GameMode, Counter> ticketsExpirados = new EnumMap<>(GameMode.class);

    public MatchmakingMetrics(MatchmakingStore store, MeterRegistry registry,
                              com.killerprotocol.matchmaking.config.MatchmakingProperties properties) {
        this.store = store;
        this.registry = registry;
        for (GameMode mode : GameMode.values()) {
            partidasCreadas.put(mode, Counter.builder(METRIC_PARTIDAS_CREATED)
                    .tag("mode", mode.name())
                    .register(registry));
            ticketsExpirados.put(mode, Counter.builder(METRIC_TICKETS_EXPIRED)
                    .tag("mode", mode.name())
                    .register(registry));
        }
        registrarTamanoCola();
    }

    @Override
    public void registrar(List<Partida> creadas, List<GameMode> expirados) {
        for (Partida partida : creadas) {
            Counter contador = partidasCreadas.get(partida.modo());
            if (contador != null) {
                contador.increment();
            }
        }
        for (GameMode mode : expirados) {
            Counter contador = ticketsExpirados.get(mode);
            if (contador != null) {
                contador.increment();
            }
        }
    }

    @Override
    public void registrarDuracionMs(long duracionMs) {
        Timer.builder(METRIC_CYCLE_DURATION)
                .register(registry)
                .record(java.time.Duration.ofMillis(duracionMs));
    }

    public void registrarTamanoCola() {
        for (GameMode mode : GameMode.values()) {
            Gauge.builder(METRIC_QUEUE_SIZE, store, s -> s.findWaiting(mode).size())
                    .tag("mode", mode.name())
                    .register(registry);
        }
    }
}