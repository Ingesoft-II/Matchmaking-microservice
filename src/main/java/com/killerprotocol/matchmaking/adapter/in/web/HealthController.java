package com.killerprotocol.matchmaking.adapter.in.web;

import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint público de salud para contenedores y orquestadores:
 * responde 200 sin autenticación (checkpoint E6 del Lab 8 Docker).
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    /**
     * Verificación de servicio: {@code GET /api/v1/salud} responde 200.
     */
    @GetMapping("/salud")
    public SaludView salud() {
        return new SaludView("UP", Instant.now());
    }

    public record SaludView(String status, Instant timestamp) { }
}
