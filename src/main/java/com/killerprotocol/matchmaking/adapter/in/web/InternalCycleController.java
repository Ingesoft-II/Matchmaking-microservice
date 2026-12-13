package com.killerprotocol.matchmaking.adapter.in.web;

import com.killerprotocol.matchmaking.adapter.in.web.dto.PartidaCreadaResponse;
import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/matchmaking")
public class InternalCycleController {

    private final RunCycleUseCase runCycle;

    public InternalCycleController(RunCycleUseCase runCycle) {
        this.runCycle = runCycle;
    }

    @PostMapping("/cycle")
    public List<PartidaCreadaResponse> cycle() {
        return runCycle.runCycle().stream().map(PartidaCreadaResponse::from).toList();
    }
}