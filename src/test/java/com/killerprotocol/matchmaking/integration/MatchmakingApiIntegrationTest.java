package com.killerprotocol.matchmaking.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class MatchmakingApiIntegrationTest {
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;

    @Test
    void encolarArcadeConIdentidadDevuelve201() throws Exception {
        http.perform(post("/api/matchmaking/tickets/arcade")
                        .header(PlayerIdentityHeader.PLAYER_ID, "player-create")
                        .contentType(MediaType.APPLICATION_JSON).content(queueBody("player-create")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("WAITING"));
    }

    @Test
    void consultarTicketCreadoDevuelve200() throws Exception {
        MvcResult created = http.perform(post("/api/matchmaking/tickets/arcade")
                        .header(PlayerIdentityHeader.PLAYER_ID, "player-query")
                        .contentType(MediaType.APPLICATION_JSON).content(queueBody("player-query")))
                .andExpect(status().isCreated()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        http.perform(get("/api/matchmaking/tickets/{id}", id)
                        .header(PlayerIdentityHeader.PLAYER_ID, "player-query"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void payloadInvalidoDevuelve400() throws Exception {
        http.perform(post("/api/matchmaking/tickets/arcade")
                        .header(PlayerIdentityHeader.PLAYER_ID, "player-invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerIds\":[],\"region\":\"\",\"latencyMs\":-1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    void consultarTicketsSinIdentidadDevuelve401ProblemJson() throws Exception {
        http.perform(get("/api/matchmaking/tickets"))
                .andExpect(status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").isString())
                .andExpect(jsonPath("$.title").isString())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void cancelarTicketInexistenteDevuelve404() throws Exception {
        http.perform(delete("/api/matchmaking/tickets/no-existe")
                        .header(PlayerIdentityHeader.PLAYER_ID, "player-cancel"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    void endpointDeSaludNoExigeIdentidad() throws Exception {
        http.perform(get("/api/v1/salud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private String queueBody(String playerId) {
        return """
                {"playerIds":["%s"],"region":"sa-east","latencyMs":38}
                """.formatted(playerId);
    }

    private static final class PlayerIdentityHeader {
        static final String PLAYER_ID = "X-Player-Id";
    }
}
