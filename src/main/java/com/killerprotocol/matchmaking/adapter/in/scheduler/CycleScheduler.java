package com.killerprotocol.matchmaking.adapter.in.scheduler;

import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleWithMetricsUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(CycleScheduler.class);

    private final RunCycleUseCase runCycle;

    public CycleScheduler(RunCycleUseCase runCycle) {
        this.runCycle = runCycle;
    }

    @Scheduled(fixedDelayString = "${matchmaking.cycle-delay-ms:2000}")
    public void tick() {
        if (runCycle instanceof RunCycleWithMetricsUseCase conMetricas) {
            conMetricas.runCycle(duracionMs -> {
                if (log.isDebugEnabled()) {
                    log.debug("Ciclo de emparejamiento finalizado en {} ms", duracionMs);
                }
            });
            return;
        }
        runCycle.runCycle();
    }
}
