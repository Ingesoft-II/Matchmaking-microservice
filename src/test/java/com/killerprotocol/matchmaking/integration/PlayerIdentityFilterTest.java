package com.killerprotocol.matchmaking.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.killerprotocol.matchmaking.adapter.in.web.PlayerIdentityFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class PlayerIdentityFilterTest {

    private static final String QUEUE_BODY = """
            {"playerIds":["p-1"],"region":"sa-east","latencyMs":38}
            """;

    @Autowired
    private MockMvc http;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/matchmaking/tickets",
            "/api/matchmaking/tickets/abc",
            "/api/matchmaking/reconnect/p-1",
            "/api/matchmaking/cycle"
    })
    void rutasDeApiSinPlayerIdResponden401ProblemJson(String ruta) throws Exception {
        http.perform(get(ruta))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").isString())
                .andExpect(jsonPath("$.title").isString())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    void postDeTicketsSinPlayerIdResponden401ProblemJson() throws Exception {
        http.perform(post("/api/matchmaking/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUEUE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void playerIdsEnBlancoResponden401ProblemJson() throws Exception {
        http.perform(post("/api/matchmaking/tickets")
                        .header(PlayerIdentityFilter.PLAYER_ID_HEADER, "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(QUEUE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void conPlayerIdLaSolicitudAlControladorPasa() throws Exception {
        String arcadeBody = """
                {"playerIds":["p-1"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                """;
        http.perform(post("/api/matchmaking/tickets")
                        .header(PlayerIdentityFilter.PLAYER_ID_HEADER, "p-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(arcadeBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITING"));
    }

    @Test
    void rutasPublicasNoExigenPlayerId() throws Exception {
        http.perform(get("/api/v1/salud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        http.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }

    @Test
    void el401NoExponeTrazasInternas() throws Exception {
        http.perform(get("/api/matchmaking/tickets"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("org.springframework"))))
                .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("com.killerprotocol"))));
    }
}