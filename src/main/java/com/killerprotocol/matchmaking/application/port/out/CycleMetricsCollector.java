package com.killerprotocol.matchmaking.application.port.out;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import java.util.List;

public interface CycleMetricsCollector {

    CycleMetricsCollector NONE = new CycleMetricsCollector() {
        @Override
        public void registrar(List<Partida> creadas, List<GameMode> expirados) {
        }

        @Override
        public void registrarDuracionMs(long duracionMs) {
        }
    };

    void registrar(List<Partida> creadas, List<GameMode> expirados);

    default void registrarDuracionMs(long duracionMs) {
    }
}