package com.killerprotocol.matchmaking.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "matchmaking.internal-token=test-internal-token",
        "security.cors.allowed-origins=*"
})
@AutoConfigureMockMvc
class MatchmakingApiIntegrationTest {

    private static final String BASE = "/api/v1/matchmaking";
    private static final String PLAYER = "p-1";
    private static final java.util.concurrent.atomic.AtomicInteger JUGADOR =
            new java.util.concurrent.atomic.AtomicInteger();

    @Autowired
    private MockMvc http;

    @Autowired
    private ObjectMapper json;

    @Test
    void postTicketsConIdentidadDevuelve202() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", PLAYER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ticketId").isNotEmpty())
                .andExpect(jsonPath("$.state").value("WAITING"))
                .andExpect(jsonPath("$.mode").value("ARCADE"))
                .andExpect(jsonPath("$.region").value("sa-east"));
    }

    @Test
    void postTicketsConSolicitanteFueraDeMembersDevuelve403ProblemJson() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", "p-ajeno")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1","p-2"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/acceso-denegado"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void postTicketsIgnoraElPlayerIdDelCuerpoYUsaElHeader() throws Exception {
        String jugador = "p-body-" + JUGADOR.incrementAndGet();
        http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", jugador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["%s","p-otro"],"playerId":"p-suplantado","mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """.formatted(jugador)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("WAITING"));
    }

    @Test
    void postTicketsConRegionInvalidaDevuelve400ProblemJson() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", PLAYER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1"],"mode":"ARCADE","region":"eu","latencyMs":38}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void getTicketCreadoDevuelve200() throws Exception {
        String jugador = "p-get-" + JUGADOR.incrementAndGet();
        MvcResult created = http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", jugador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["%s"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """.formatted(jugador)))
                .andExpect(status().isAccepted())
                .andReturn();
        String ticketId = json.readTree(created.getResponse().getContentAsString()).get("ticketId").asText();

        http.perform(get(BASE + "/tickets/" + ticketId).header("X-Player-Id", jugador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(ticketId))
                .andExpect(jsonPath("$.state").value("WAITING"));
    }

    @Test
    void getTicketInexistenteDevuelve404ProblemJson() throws Exception {
        http.perform(get(BASE + "/tickets/no-existe").header("X-Player-Id", PLAYER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void deleteTicketWaitingDevuelve204() throws Exception {
        String jugador = "p-del-" + JUGADOR.incrementAndGet();
        MvcResult created = http.perform(post(BASE + "/tickets")
                        .header("X-Player-Id", jugador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["%s"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """.formatted(jugador)))
                .andExpect(status().isAccepted())
                .andReturn();
        String ticketId = json.readTree(created.getResponse().getContentAsString()).get("ticketId").asText();

        http.perform(delete(BASE + "/tickets/" + ticketId).header("X-Player-Id", jugador))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteTicketInexistenteDevuelve404ProblemJson() throws Exception {
        http.perform(delete(BASE + "/tickets/no-existe").header("X-Player-Id", PLAYER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void activeMatchSinPartidaDevuelve404ProblemJson() throws Exception {
        http.perform(get(BASE + "/players/me/active-match").header("X-Player-Id", PLAYER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void endpointDeSaludNoExigeIdentidad() throws Exception {
        http.perform(get("/api/v1/salud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void cicloInternoSinTokenDevuelve401ProblemJson() throws Exception {
        http.perform(post("/internal/v1/matchmaking/cycle"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void cicloInternoConTokenDevuelve200() throws Exception {
        http.perform(post("/internal/v1/matchmaking/cycle")
                        .header("X-Internal-Token", "test-internal-token"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }
}
