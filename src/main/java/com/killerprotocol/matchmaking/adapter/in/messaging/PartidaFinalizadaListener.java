package com.killerprotocol.matchmaking.adapter.in.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.killerprotocol.matchmaking.application.port.in.FinishPartidaUseCase;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "matchmaking.events.broker", havingValue = "rabbit")
public class PartidaFinalizadaListener {

    private static final Logger log = LoggerFactory.getLogger(PartidaFinalizadaListener.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PartidaFinalizadaEvent(
            String eventId,
            Instant occurredAt,
            Integer version,
            String partidaId,
            String mode,
            String map,
            String region,
            List<PlayerEntry> teamA,
            List<PlayerEntry> teamB) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlayerEntry(@JsonProperty("playerId") String playerId) {
    }

    private final FinishPartidaUseCase finishPartida;
    private final Set<String> procesados = ConcurrentHashMap.newKeySet();

    public PartidaFinalizadaListener(FinishPartidaUseCase finishPartida) {
        this.finishPartida = finishPartida;
    }

    public void onMessage(PartidaFinalizadaEvent evento) {
        if (evento == null || evento.eventId() == null || evento.eventId().isBlank()) {
            log.warn("Evento partida.finalizada sin eventId; se descarta.");
            return;
        }

        if (evento.partidaId() == null || evento.partidaId().isBlank()) {
            throw new IllegalArgumentException(
                    "Evento partida.finalizada sin partidaId (eventId=" + evento.eventId() + ").");
        }
        List<PlayerId> jugadores = jugadoresDelEvento(evento);
        if (jugadores.isEmpty()) {
            throw new IllegalArgumentException(
                    "Evento partida.finalizada sin jugadores (eventId=" + evento.eventId() + ").");
        }

        if (!procesados.add(evento.eventId())) {
            log.info("Evento {} ya procesado; se ignora (idempotencia).", evento.eventId());
            return;
        }
        try {
            finishPartida.onPartidaFinalizada(new PartidaId(evento.partidaId()), jugadores);
            log.info("Partida {} finalizada; {} jugadores liberados.",
                    evento.partidaId(), jugadores.size());
        } catch (RuntimeException e) {
            // Si falla el procesamiento, el eventId vuelve a estar disponible para reintentos (C.4).
            procesados.remove(evento.eventId());
            throw e;
        }
    }

    private List<PlayerId> jugadoresDelEvento(PartidaFinalizadaEvent evento) {
        Stream<PlayerEntry> equipoA = evento.teamA() == null ? Stream.empty() : evento.teamA().stream();
        Stream<PlayerEntry> equipoB = evento.teamB() == null ? Stream.empty() : evento.teamB().stream();
        return Stream.concat(equipoA, equipoB)
                .filter(Objects::nonNull)
                .map(PartidaFinalizadaListener.PlayerEntry::playerId)
                .filter(id -> id != null && !id.isBlank())
                .map(PlayerId::new)
                .toList();
    }

    @RabbitListener(queues = "matchmaking.partida.finalizada")
    public void escuchar(PartidaFinalizadaEvent evento) {
        onMessage(evento);
    }
}