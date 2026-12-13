package com.killerprotocol.matchmaking.application.port.in;

import com.killerprotocol.matchmaking.domain.model.Partida;
import java.util.List;

public interface RunCycleWithMetricsUseCase {

    List<Partida> runCycle(ObservadorDuracion observador);

    @FunctionalInterface
    interface ObservadorDuracion {
        void duracionMs(long duracionMs);
    }
}