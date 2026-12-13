package com.killerprotocol.matchmaking.adapter.out.broker;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.support.TestProperties;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BrokerPublisherContractTest {

    private static final Instant AHORA = Instant.parse("2026-11-25T19:12:02Z");

    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private InMemoryBrokerClient broker;
    private BrokerPublisher publisher;

    @BeforeEach
    void inicializar() {
        broker = new InMemoryBrokerClient();
        publisher = new BrokerPublisher(broker, json, TestProperties.porDefecto(), null);
    }

    @Test
    void partidaCreadaPublicadaCumpleLaFixture() throws Exception {
        publisher.partidaCreada(partidaRankeada());

        JsonNode evento = leerFixture("partida.creada.example.json");
        List<InMemoryBrokerClient.Message> mensajes = broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA);

        assertThat(mensajes).hasSize(1);
        JsonNode publicado = json.readTree(mensajes.getFirst().body());
        assertThat(campoDe(publicado)).containsAll(campoDe(evento));
        assertThat(publicado.get("mode").asText()).isEqualTo("RANKED");
        assertThat(publicado.get("map").asText()).isEqualTo(evento.get("map").asText());
        assertThat(publicado.get("region").asText()).isEqualTo(evento.get("region").asText());
        assertThat(publicado.get("server").get("serverId").asText()).isEqualTo("gs-12");
        assertThat(publicado.get("server").get("host").asText()).isEqualTo("10.0.3.12");
        assertThat(publicado.get("server").get("port").asInt()).isEqualTo(27015);
        assertThat(publicado.get("server").has("token")).isFalse();
        assertThat(publicado.get("teamA")).hasSize(5);
        assertThat(publicado.get("teamB")).hasSize(5);
        assertThat(publicado.get("teamA").get(0).get("playerId").asText()).isEqualTo("p-1");
        assertThat(publicado.get("teamA").get(0).get("rating").asInt()).isEqualTo(1510);
        assertThat(publicado.get("teamB").get(0).get("playerId").asText()).isEqualTo("p-6");
        assertThat(publicado.get("teamB").get(0).get("rating").asInt()).isEqualTo(1498);
    }

    @Test
    void ticketCanceladoPublicadoCumpleLaFixture() throws Exception {
        publisher.ticketCancelado(ticket("t-9f1", "p-1", GameMode.RANKED, "sa-east"));

        JsonNode fixture = leerFixture("ticket.cancelado.example.json");
        List<InMemoryBrokerClient.Message> mensajes = broker.mensajes(BrokerPublisher.RK_TICKET_CANCELADO);

        assertThat(mensajes).hasSize(1);
        JsonNode publicado = json.readTree(mensajes.getFirst().body());
        assertThat(campoDe(publicado)).containsAll(campoDe(fixture));
        assertThat(publicado.get("ticketId").asText()).isEqualTo("t-9f1");
        assertThat(publicado.get("playerIds").get(0).asText()).isEqualTo("p-1");
        assertThat(publicado.get("mode").asText()).isEqualTo("RANKED");
        assertThat(publicado.get("region").asText()).isEqualTo("sa-east");
    }

    @Test
    void ticketExpiradoPublicadoCumpleLaFixture() throws Exception {
        publisher.ticketExpirado(ticket("t-9f2", "p-2", GameMode.ARCADE, "sa-east"));

        JsonNode fixture = leerFixture("ticket.expirado.example.json");
        List<InMemoryBrokerClient.Message> mensajes = broker.mensajes(BrokerPublisher.RK_TICKET_EXPIRADO);

        assertThat(mensajes).hasSize(1);
        JsonNode publicado = json.readTree(mensajes.getFirst().body());
        assertThat(campoDe(publicado)).containsAll(campoDe(fixture));
        assertThat(publicado.get("ticketId").asText()).isEqualTo("t-9f2");
        assertThat(publicado.get("playerIds").get(0).asText()).isEqualTo("p-2");
        assertThat(publicado.get("mode").asText()).isEqualTo("ARCADE");
        assertThat(publicado.get("region").asText()).isEqualTo("sa-east");
    }

    @Test
    void eventoConVersionEsSerializadoComoEntero() throws Exception {
        publisher.ticketCancelado(ticket("t-9f1", "p-1", GameMode.RANKED, "sa-east"));

        JsonNode publicado = json.readTree(broker.mensajes(BrokerPublisher.RK_TICKET_CANCELADO)
                .getFirst().body());

        assertThat(publicado.get("version").isInt()).isTrue();
        assertThat(publicado.get("version").asInt()).isEqualTo(1);
        assertThat(publicado.get("eventId").asText()).isNotBlank();
        assertThat(publicado.get("occurredAt").asText()).isNotBlank();
    }

    // -- utilidades -----------------------------------------------------------

    private JsonNode leerFixture(String nombre) throws Exception {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("contract/" + nombre)) {
            assertThat(is).as("Fixture %s presente", nombre).isNotNull();
            return json.readTree(is);
        }
    }

    private java.util.List<String> campoDe(JsonNode nodo) {
        java.util.List<String> campos = new java.util.ArrayList<>();
        nodo.fieldNames().forEachRemaining(campos::add);
        return campos;
    }

    private Partida partidaRankeada() {
        List<Jugador> equipoA = List.of(
                new Jugador(new PlayerId("p-1"), 1510),
                new Jugador(new PlayerId("p-2"), 1500),
                new Jugador(new PlayerId("p-3"), 1490),
                new Jugador(new PlayerId("p-4"), 1480),
                new Jugador(new PlayerId("p-5"), 1470));
        List<Jugador> equipoB = List.of(
                new Jugador(new PlayerId("p-6"), 1498),
                new Jugador(new PlayerId("p-7"), 1488),
                new Jugador(new PlayerId("p-8"), 1478),
                new Jugador(new PlayerId("p-9"), 1468),
                new Jugador(new PlayerId("p-10"), 1458));
        return new Partida(new PartidaId("m-77"), GameMode.RANKED, "Bunker", "sa-east",
                equipoA, equipoB, 128, 2400, new ReglasAntiCheat(true),
                new ServerInfo("gs-12", "10.0.3.12", 27015, "token-secreto"), AHORA);
    }

    private Ticket ticket(String id, String jugador, GameMode modo, String region) {
        return new Ticket(new TicketId(id),
                new Party(new PartyId("party-" + id), List.of(new PlayerId(jugador))),
                modo, region, 38, AHORA);
    }
}