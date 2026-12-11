package com.killerprotocol.matchmaking.adapter.out.broker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.application.event.PartidaCreadaEvent;
import com.killerprotocol.matchmaking.application.event.TicketCanceladoEvent;
import com.killerprotocol.matchmaking.application.event.TicketExpiradoEvent;
import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class BrokerPublisher implements EventPublisher {

    public static final String RK_PARTIDA_CREADA = "partida.creada";
    public static final String RK_TICKET_CANCELADO = "ticket.cancelado";
    public static final String RK_TICKET_EXPIRADO = "ticket.expirado";

    private static final Logger log = LoggerFactory.getLogger(BrokerPublisher.class);

    private final BrokerClient broker;
    private final ObjectMapper json;
    private final int maxAttempts;
    private final Duration initialBackoff;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    public BrokerPublisher(BrokerClient broker,
                           ObjectMapper json,
                           @Value("${matchmaking.events.max-attempts:3}") int maxAttempts,
                           @Value("${matchmaking.events.initial-backoff-ms:200}") long initialBackoffMs,
                           io.micrometer.core.instrument.MeterRegistry metrics) {
        this.broker = broker;
        this.json = json;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialBackoff = Duration.ofMillis(initialBackoffMs);
        this.metrics = metrics;
    }

    @Override
    public void partidaCreada(Partida partida) {
        PartidaCreadaEvent evento = new PartidaCreadaEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                1,
                partida.id().value(),
                partida.modo().name(),
                partida.mapa(),
                partida.region(),
                new PartidaCreadaEvent.Server(
                        partida.servidor().serverId(),
                        partida.servidor().host(),
                        partida.servidor().port()),
                jugadores(partida.equipoA()),
                jugadores(partida.equipoB()));
        publicar(RK_PARTIDA_CREADA, evento);
    }

    @Override
    public void ticketCancelado(Ticket ticket) {
        TicketCanceladoEvent evento = new TicketCanceladoEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                1,
                ticket.id().value(),
                ticket.party().members().stream().map(m -> m.value()).toList(),
                ticket.mode().name(),
                ticket.region());
        publicar(RK_TICKET_CANCELADO, evento);
    }

    @Override
    public void ticketExpirado(Ticket ticket) {
        TicketExpiradoEvent evento = new TicketExpiradoEvent(
                UUID.randomUUID().toString(),
                Instant.now(),
                1,
                ticket.id().value(),
                ticket.party().members().stream().map(m -> m.value()).toList(),
                ticket.mode().name(),
                ticket.region());
        publicar(RK_TICKET_EXPIRADO, evento);
    }

    void publicar(String routingKey, Object evento) {
        String body;
        try {
            body = json.writeValueAsString(evento);
        } catch (JsonProcessingException e) {
            log.error("No se pudo serializar el evento {}: {}", routingKey, evento, e);
            registrarFallo(routingKey);
            return;
        }
        publicar(routingKey, body, evento);
    }

    private void publicar(String routingKey, String body, Object evento) {
        Duration backoff = initialBackoff;
        for (int intento = 1; intento <= maxAttempts; intento++) {
            try {
                broker.publish(routingKey, body);
                if (intento > 1) {
                    log.info("Evento {} publicado en el intento {}", routingKey, intento);
                }
                return;
            } catch (RuntimeException e) {
                log.warn("Fallo al publicar {} (intento {}/{}): {}",
                        routingKey, intento, maxAttempts, e.getMessage());
                if (intento < maxAttempts) {
                    try {
                        Thread.sleep(backoff.toMillis());
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    backoff = backoff.multipliedBy(2);
                }
            }
        }
        log.error("PUBLICACION DEFINITIVA FALLIDA. routingKey={} evento={}", routingKey, evento);
        registrarFallo(routingKey);
    }

    private void registrarFallo(String routingKey) {
        if (metrics != null) {
            metrics.counter("matchmaking.events.publish.failed", "routingKey", routingKey).increment();
        }
    }

    private static List<PartidaCreadaEvent.PlayerEntry> jugadores(
            List<com.killerprotocol.matchmaking.domain.model.Jugador> equipo) {
        return equipo.stream()
                .map(j -> new PartidaCreadaEvent.PlayerEntry(j.id().value(), j.rating()))
                .toList();
    }
}