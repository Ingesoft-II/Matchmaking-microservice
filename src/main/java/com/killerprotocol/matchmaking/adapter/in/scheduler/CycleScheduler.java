package com.killerprotocol.matchmaking.adapter.in.scheduler;

import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleWithMetricsUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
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
    @SchedulerLock(name = "${matchmaking.lock.name:matchmaking-cycle}",
            lockAtMostFor = "${matchmaking.lock.lock-at-most-for:10s}",
            lockAtLeastFor = "${matchmaking.lock.lock-at-least-for:0s}")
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
