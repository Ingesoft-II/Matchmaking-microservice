package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.adapter.in.web.PlayerIdentityFilter;
import com.killerprotocol.matchmaking.adapter.out.broker.BrokerPublisher;
import com.killerprotocol.matchmaking.adapter.out.broker.InMemoryBrokerClient;
import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "matchmaking.internal-token=test-internal-token",
        "stub.progreso.port=0",
        "stub.orquestador.port=0"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class MatchmakingEndToEndTest {

    private static final String BASE = "/api/v1/matchmaking";
    private static final String REGION = "sa-east";
    private static final String INTERNAL_TOKEN = "test-internal-token";

    @Autowired
    private MockMvc http;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private InMemoryMatchmakingStore store;

    @Autowired
    private InMemoryBrokerClient broker;

    @Autowired
    private com.killerprotocol.matchmaking.demo.StubServers stubs;

    @BeforeEach
    void limpiarEstado() {
        broker.limpiar();
        stubs.reiniciarContadores();
        stubs.limpiarReservas();
    }

    @Test
    void diezTicketsPorHttpFormanUnaPartidaYPublicanPartidaCreada() throws Exception {
        String partidaId = null;
        java.util.List<String> ticketIds = new java.util.ArrayList<>();

        for (int i = 1; i <= 10; i++) {
            String jugador = "e2e-p-" + i;
            MvcResult creado = http.perform(post(BASE + "/tickets")
                            .header(PlayerIdentityFilter.PLAYER_ID_HEADER, jugador)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"members":["%s"],"mode":"ARCADE","region":"%s","latencyMs":38}
                                    """.formatted(jugador, REGION)))
                    .andExpect(status().isAccepted())
                    .andReturn();
            JsonNode cuerpo = json.readTree(creado.getResponse().getContentAsString());
            ticketIds.add(cuerpo.get("ticketId").asText());
            assertThat(cuerpo.get("state").asText()).isEqualTo("WAITING");
        }

        ejecutarCiclo();

        // Los diez tickets quedan MATCHED con el mismo partidaId.
        for (int i = 0; i < ticketIds.size(); i++) {
            MvcResult obtenido = http.perform(org.springframework.test.web.servlet.request
                            .MockMvcRequestBuilders.get(BASE + "/tickets/" + ticketIds.get(i))
                            .header(PlayerIdentityFilter.PLAYER_ID_HEADER, "e2e-p-" + (i + 1)))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode cuerpo = json.readTree(obtenido.getResponse().getContentAsString());
            assertThat(cuerpo.get("state").asText())
                    .as("ticket %d del grupo", i + 1)
                    .isEqualTo("MATCHED");
            String idPartida = cuerpo.get("partidaId").asText();
            assertThat(idPartida).isNotBlank();
            if (partidaId == null) {
                partidaId = idPartida;
            } else {
                assertThat(idPartida)
                        .as("todos los tickets comparten el mismo partidaId")
                        .isEqualTo(partidaId);
            }
        }

        assertThat(broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA)).hasSize(1);
        String evento = broker.mensajes(BrokerPublisher.RK_PARTIDA_CREADA).getFirst().body();
        assertThat(evento).contains("\"mode\":\"ARCADE\"");
        assertThat(evento).contains("\"region\":\"" + REGION + "\"");
        assertThat(evento).contains("\"partidaId\":\"" + partidaId + "\"");

        assertThat(stubs.solicitudesOrquestador()).isPositive();
        assertThat(stubs.solicitudesProgreso()).isZero();
    }

    private void ejecutarCiclo() throws Exception {
        http.perform(post("/internal/v1/matchmaking/cycle")
                        .header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk());
    }
}