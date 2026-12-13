package com.killerprotocol.matchmaking.adapter.in.web.dto;

import com.killerprotocol.matchmaking.domain.model.GameMode;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateTicketRequest(
        @NotEmpty(message = "debe incluir al menos un jugador")
        @Size(max = 5, message = "debe tener como máximo 5 jugadores")
        List<@NotBlank(message = "no puede estar vacío") String> members,

        @NotNull(message = "es obligatorio")
        GameMode mode,

        @NotBlank(message = "no puede estar vacía")
        @Pattern(regexp = "sa-east|na-east|eu-west", message = "debe ser una de: sa-east, na-east, eu-west")
        String region,

        @Min(value = 0, message = "no puede ser negativa")
        int latencyMs) {
}