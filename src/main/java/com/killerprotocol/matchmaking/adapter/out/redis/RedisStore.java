package com.killerprotocol.matchmaking.adapter.out.redis;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.StoreHealth;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.domain.state.TicketState;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("compose")
public class RedisStore implements MatchmakingStore, StoreHealth {

    private static final Logger log = LoggerFactory.getLogger(RedisStore.class);

    private static final String PREFIJO_TICKET = "mm:ticket:";
    private static final String PREFIJO_COLA = "mm:queue:";
    private static final String PREFIJO_PARTIDA = "mm:partida:";
    private static final String PREFIJO_JUGADOR_TICKET = "mm:player:";
    private static final String SUFIJO_TICKET = ":ticket";
    private static final String SUFIJO_PARTIDA = ":partida";
    private static final String ESTADO_ESPERA = "WAITING";

    private final RedisClient redis;
    private final ObjectMapper json;
    private final long ttlTicketMs;
    private final long ttlPartidaMs;
    private final ReentrantLock commitLock = new ReentrantLock();

    public RedisStore(RedisClient redis, ObjectMapper json,
                      @Value("${matchmaking.max-wait-sec.ranked:300}") int maxWaitSec,
                      @Value("${matchmaking.partida-ttl-hours:3}") int partidaTtlHours) {
        this.redis = redis;
        this.json = json;
        this.ttlTicketMs = Duration.ofSeconds(Math.max(60, maxWaitSec) * 2L).toMillis();
        this.ttlPartidaMs = Duration.ofHours(Math.max(1, partidaTtlHours)).toMillis();
    }

    // -- serialización interna del adaptador ---------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TicketJson(
            @JsonProperty("id") String id,
            @JsonProperty("partyId") String partyId,
            @JsonProperty("members") List<String> members,
            @JsonProperty("mode") String mode,
            @JsonProperty("region") String region,
            @JsonProperty("latencyMs") int latencyMs,
            @JsonProperty("createdAt") String createdAt,
            @JsonProperty("rating") Integer rating,
            @JsonProperty("state") String state,
            @JsonProperty("partidaId") String partidaId,
            @JsonProperty("version") long version) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PartidaJson(
            @JsonProperty("id") String id,
            @JsonProperty("modo") String modo,
            @JsonProperty("mapa") String mapa,
            @JsonProperty("region") String region,
            @JsonProperty("equipoA") List<JugadorJson> equipoA,
            @JsonProperty("equipoB") List<JugadorJson> equipoB,
            @JsonProperty("tickRate") int tickRate,
            @JsonProperty("duracionEstimadaSeg") int duracionEstimadaSeg,
            @JsonProperty("reglasAntiCheat") ReglasJson reglasAntiCheat,
            @JsonProperty("servidor") ServidorJson servidor,
            @JsonProperty("creadaEn") String creadaEn) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record JugadorJson(@JsonProperty("id") String id, @JsonProperty("rating") Integer rating) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ReglasJson(@JsonProperty("estricto") boolean estricto) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ServidorJson(@JsonProperty("serverId") String serverId, @JsonProperty("host") String host,
                        @JsonProperty("port") int port, @JsonProperty("token") String token) {
    }

    // -- MatchmakingStore ----------------------------------------------------

    @Override
    public void save(Ticket ticket) {
        Map<String, String> campos = new HashMap<>();
        campos.put("id", ticket.id().value());
        campos.put("partyId", ticket.party().id().value());
        campos.put("members", String.join(",", ticket.party().members().stream().map(PlayerId::value).toList()));
        campos.put("mode", ticket.mode().name());
        campos.put("region", ticket.region());
        campos.put("latencyMs", String.valueOf(ticket.latencyMs()));
        campos.put("createdAt", ticket.createdAt().toString());
        campos.put("rating", ticket.rating() == null ? "" : String.valueOf(ticket.rating()));
        campos.put("state", ticket.estado().name());
        campos.put("partidaId", ticket.partidaId() == null ? "" : ticket.partidaId().value());
        campos.put("version", String.valueOf(ticket.version()));

        String claveTicket = claveTicket(ticket.id());
        Map<String, String> sobrescritos = redis.hset(claveTicket, campos);
        redis.expire(claveTicket, Duration.ofMillis(ttlTicketMs));

        boolean estabaEnEspera = sobrescritos.isEmpty()
                || !ESTADO_ESPERA.equals(sobrescritos.get("state"))
                || !sobrescritos.containsKey("state");
        String estado = ticket.estado().name();
        boolean activo = ESTADO_ESPERA.equals(estado) || "MATCHED".equals(estado);
        if (ESTADO_ESPERA.equals(estado) && estabaEnEspera) {
            redis.zadd(claveCola(ticket.mode()), ticket.createdAt().toEpochMilli(), ticket.id().value());
        }
        if (!ESTADO_ESPERA.equals(estado)) {
            redis.zrem(claveCola(ticket.mode()), ticket.id().value());
        }
        if (activo) {
            for (PlayerId miembro : ticket.party().members()) {
                redis.set(claveJugadorTicket(miembro), ticket.id().value(), Duration.ofMillis(ttlTicketMs));
            }
        } else {
            for (PlayerId miembro : ticket.party().members()) {
                redis.del(claveJugadorTicket(miembro));
            }
        }
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode) {
        return findWaiting(mode, null);
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode, String region) {
        List<String> ids = redis.zrangeByScore(claveCola(mode), Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY);
        List<Ticket> tickets = new ArrayList<>();
        for (String id : ids) {
            Optional<Ticket> ticket = findById(new TicketId(id));
            if (ticket.isEmpty()) {
                redis.zrem(claveCola(mode), id);
                continue;
            }
            Ticket valor = ticket.get();
            if (!ESTADO_ESPERA.equals(valor.estado().name())) {
                redis.zrem(claveCola(mode), id);
                continue;
            }
            if (region != null && !valor.region().equalsIgnoreCase(region.trim())) {
                continue;
            }
            tickets.add(valor);
        }
        tickets.sort(Comparator.comparing(Ticket::createdAt).thenComparing(t -> t.id().value()));
        return tickets;
    }

    @Override
    public Optional<Ticket> findById(TicketId id) {
        Map<String, String> campos = redis.hgetAll(claveTicket(id));
        if (campos.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(desdeHash(campos));
    }

    @Override
    public List<Ticket> findAll() {
        List<Ticket> tickets = new ArrayList<>();
        for (GameMode mode : GameMode.values()) {
            for (String id : redis.zrangeByScore(claveCola(mode), Double.NEGATIVE_INFINITY,
                    Double.POSITIVE_INFINITY)) {
                findById(new TicketId(id)).ifPresent(tickets::add);
            }
        }
        tickets.sort(Comparator.comparing(Ticket::createdAt).reversed());
        return tickets;
    }

    @Override
    public void saveMatch(Partida partida) {
        redis.set(clavePartida(partida.id()), serializarPartida(partida), Duration.ofMillis(ttlPartidaMs));
        for (PlayerId jugador : partida.todosLosJugadores()) {
            redis.set(claveJugadorPartida(jugador), partida.id().value(),
                    Duration.ofMillis(ttlPartidaMs));
        }
    }

    @Override
    public Optional<Partida> findActiveMatch(PlayerId playerId) {
        String partidaId = redis.get(claveJugadorPartida(playerId));
        if (partidaId == null || partidaId.isBlank()) {
            return Optional.empty();
        }
        String jsonPartida = redis.get(clavePartida(new PartidaId(partidaId)));
        if (jsonPartida == null || jsonPartida.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(desdeJsonPartida(jsonPartida));
    }

    @Override
    public Optional<Ticket> findActiveTicketOf(PlayerId playerId) {
        String ticketId = redis.get(claveJugadorTicket(playerId));
        if (ticketId == null || ticketId.isBlank()) {
            return Optional.empty();
        }
        return findById(new TicketId(ticketId))
                .filter(t -> ESTADO_ESPERA.equals(t.estado().name()) || "MATCHED".equals(t.estado().name()));
    }

    @Override
    public boolean commitMatch(Partida partida, List<Ticket> tickets) {
        commitLock.lock();
        try {
            List<String> clavesTicket = tickets.stream().map(t -> claveTicket(t.id())).toList();
            List<String> claves = SpringRedisClient.clavesCommitMatch(
                    clavePartida(partida.id()), clavesTicket, claveCola(partida.modo()));

            List<String> argumentos = new ArrayList<>();
            argumentos.add(partida.id().value());
            argumentos.add(partida.modo().name());
            argumentos.add(serializarPartida(partida));
            argumentos.add(String.valueOf(ttlPartidaMs / 1000));
            for (Ticket ticket : tickets) {
                argumentos.add(ticket.id().value());
                argumentos.add(String.valueOf(ticket.version()));
                argumentos.add(String.join(",", ticket.party().members().stream()
                        .map(PlayerId::value).toList()));
            }
            return redis instanceof SpringRedisClient cliente
                    ? cliente.commitMatch(claves, argumentos)
                    : commitEnMemoria(partida, tickets);
        } finally {
            commitLock.unlock();
        }
    }

    @Override
    public void releasePartida(PartidaId partidaId, List<PlayerId> jugadores) {
        if (partidaId == null) {
            return;
        }
        List<PlayerId> aLiberar = jugadores == null ? List.of() : List.copyOf(jugadores);

        List<String> claves = new ArrayList<>();
        claves.add(clavePartida(partidaId));
        for (PlayerId jugador : aLiberar) {
            claves.add(claveJugadorPartida(jugador));
        }

        if (redis instanceof SpringRedisClient cliente) {
            cliente.releasePartida(claves, List.of(partidaId.value(), String.valueOf(ttlPartidaMs / 1000)));
        } else {
            for (PlayerId jugador : aLiberar) {
                redis.del(claveJugadorPartida(jugador));
            }
            redis.set(clavePartida(partidaId) + ":terminada", "1", Duration.ofMillis(ttlPartidaMs));
        }

        for (PlayerId jugador : aLiberar) {
            retirarTicketDePartida(jugador, partidaId);
        }
    }

    private void retirarTicketDePartida(PlayerId jugador, PartidaId partidaId) {
        String ticketId = redis.get(claveJugadorTicket(jugador));
        if (ticketId == null || ticketId.isBlank()) {
            return;
        }
        String claveTicket = claveTicket(new TicketId(ticketId));
        Map<String, String> campos = redis.hgetAll(claveTicket);
        if (campos.isEmpty() || !partidaId.value().equals(campos.getOrDefault("partidaId", ""))) {
            return;
        }
        redis.del(claveTicket);
        redis.del(claveJugadorTicket(jugador));
    }

    @Override
    public boolean disponible() {
        try {
            redis.hgetAll(PREFIJO_COLA + GameMode.ARCADE.name());
            return true;
        } catch (RuntimeException e) {
            log.warn("Redis no disponible: {}", e.getMessage());
            return false;
        }
    }

    // -- helpers -------------------------------------------------------------

    private boolean commitEnMemoria(Partida partida, List<Ticket> tickets) {
        List<Ticket> almacenados = new ArrayList<>();
        for (Ticket ticket : tickets) {
            Ticket actual = findById(ticket.id()).orElse(null);
            if (actual == null || !ESTADO_ESPERA.equals(actual.estado().name())
                    || actual.version() != ticket.version()) {
                return false;
            }
            almacenados.add(actual);
        }
        for (Ticket actual : almacenados) {
            Ticket emparejado = Ticket.fromStored(actual.id(), actual.party(), actual.mode(),
                    actual.region(), actual.latencyMs(), actual.createdAt(), actual.rating(),
                    com.killerprotocol.matchmaking.domain.state.TicketState.fromName("MATCHED"),
                    partida.id(), actual.version() + 1);
            save(emparejado);
        }
        saveMatch(partida);
        return true;
    }

    private Ticket desdeHash(Map<String, String> campos) {
        try {
            String id = campos.getOrDefault("id", "");
            Party party = new Party(new PartyId(campos.getOrDefault("partyId", id)),
                    List.of(campos.getOrDefault("members", "").split(","))
                            .stream().filter(s -> !s.isBlank()).map(PlayerId::new).toList());
            GameMode modo = GameMode.valueOf(campos.getOrDefault("mode", "ARCADE"));
            String region = campos.getOrDefault("region", "sa-east");
            int latencyMs = Integer.parseInt(campos.getOrDefault("latencyMs", "0"));
            Instant createdAt = Instant.parse(campos.getOrDefault("createdAt", Instant.now().toString()));
            String rating = campos.getOrDefault("rating", "");
            Integer ratingValor = rating.isBlank() ? null : Integer.valueOf(rating);
            TicketState estado = TicketState.fromName(campos.getOrDefault("state", "WAITING"));
            String partidaId = campos.getOrDefault("partidaId", "");
            long version = Long.parseLong(campos.getOrDefault("version", "0"));
            return Ticket.fromStored(new TicketId(id), party, modo, region, latencyMs, createdAt,
                    ratingValor, estado, partidaId.isBlank() ? null : new PartidaId(partidaId), version);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Ticket corrupto en Redis: " + campos, e);
        }
    }

    private String serializarPartida(Partida partida) {
        try {
            return json.writeValueAsString(aJson(partida));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar la partida " + partida.id().value(), e);
        }
    }

    private PartidaJson aJson(Partida partida) {
        return new PartidaJson(
                partida.id().value(),
                partida.modo().name(),
                partida.mapa(),
                partida.region(),
                partida.equipoA().stream().map(this::aJson).toList(),
                partida.equipoB().stream().map(this::aJson).toList(),
                partida.tickRate(),
                partida.duracionEstimadaSeg(),
                new ReglasJson(partida.reglasAntiCheat().estricto()),
                new ServidorJson(partida.servidor().serverId(), partida.servidor().host(),
                        partida.servidor().port(), partida.servidor().token()),
                partida.creadaEn().toString());
    }

    private JugadorJson aJson(Jugador jugador) {
        return new JugadorJson(jugador.id().value(), jugador.rating());
    }

    private Partida desdeJsonPartida(String contenido) {
        try {
            PartidaJson jsonPartida = json.readValue(contenido, PartidaJson.class);
            return new Partida(
                    new PartidaId(jsonPartida.id()),
                    GameMode.valueOf(jsonPartida.modo()),
                    jsonPartida.mapa(),
                    jsonPartida.region(),
                    jsonPartida.equipoA().stream().map(this::desdeJson).toList(),
                    jsonPartida.equipoB().stream().map(this::desdeJson).toList(),
                    jsonPartida.tickRate(),
                    jsonPartida.duracionEstimadaSeg(),
                    new ReglasAntiCheat(jsonPartida.reglasAntiCheat().estricto()),
                    new ServerInfo(jsonPartida.servidor().serverId(), jsonPartida.servidor().host(),
                            jsonPartida.servidor().port(), jsonPartida.servidor().token()),
                    Instant.parse(jsonPartida.creadaEn()));
        } catch (Exception e) {
            throw new IllegalStateException("Partida corrupta en Redis", e);
        }
    }

    private Jugador desdeJson(JugadorJson json) {
        return new Jugador(new PlayerId(json.id()), json.rating());
    }

    private String claveTicket(TicketId id) {
        return PREFIJO_TICKET + id.value();
    }

    private String claveCola(GameMode mode) {
        return PREFIJO_COLA + mode.name();
    }

    private String clavePartida(PartidaId id) {
        return PREFIJO_PARTIDA + id.value();
    }

    private String claveJugadorTicket(PlayerId playerId) {
        return PREFIJO_JUGADOR_TICKET + playerId.value() + SUFIJO_TICKET;
    }

    private String claveJugadorPartida(PlayerId playerId) {
        return PREFIJO_JUGADOR_TICKET + playerId.value() + SUFIJO_PARTIDA;
    }
}