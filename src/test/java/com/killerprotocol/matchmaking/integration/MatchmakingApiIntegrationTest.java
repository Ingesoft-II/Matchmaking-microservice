package com.killerprotocol.matchmaking.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.domain.model.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** HTTP-level checks for the ticket flow used by the web client. */
@SpringBootTest
@AutoConfigureMockMvc
class MatchmakingApiIntegrationTest {
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;

    @Test
    void encolarArcadeConTokenDevuelve201() throws Exception {
        http.perform(post("/api/matchmaking/tickets/arcade").header(HttpHeaders.AUTHORIZATION, bearer(Role.CASUAL))
                        .contentType(MediaType.APPLICATION_JSON).content(queueBody("player-create")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("WAITING"));
    }

    @Test
    void consultarTicketCreadoDevuelve200() throws Exception {
        String token = bearer(Role.CASUAL);
        MvcResult created = http.perform(post("/api/matchmaking/tickets/arcade").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content(queueBody("player-query")))
                .andExpect(status().isCreated()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        http.perform(get("/api/matchmaking/tickets/{id}", id).header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void payloadInvalidoDevuelve400() throws Exception {
        http.perform(post("/api/matchmaking/tickets/arcade").header(HttpHeaders.AUTHORIZATION, bearer(Role.CASUAL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerIds\":[],\"region\":\"\",\"latencyMs\":-1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    void consultarTicketsSinTokenDevuelve401() throws Exception {
        http.perform(get("/api/matchmaking/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    void rolCasualNoPuedeEncolarRankedYDevuelve403() throws Exception {
        http.perform(post("/api/matchmaking/tickets/ranked").header(HttpHeaders.AUTHORIZATION, bearer(Role.CASUAL))
                        .contentType(MediaType.APPLICATION_JSON).content(queueBody("player-forbidden")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    void cancelarTicketInexistenteDevuelve404() throws Exception {
        http.perform(delete("/api/matchmaking/tickets/no-existe").header(HttpHeaders.AUTHORIZATION, bearer(Role.CASUAL)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").isString());
    }

    private String bearer(Role role) throws Exception {
        String suffix = UUID.randomUUID().toString();
        String email = "integration-" + suffix + "@killerprotocol.com";
        String password = "PasswordSegura123!";
        http.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"playerId":"player-%s","email":"%s","password":"%s","role":"%s"}
                                """.formatted(suffix, email, password, role.name())))
                .andExpect(status().isCreated());
        MvcResult result = http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        return "Bearer " + body.get("accessToken").asText();
    }

    private String queueBody(String playerId) {
        return """
                {"playerIds":["%s"],"region":"sa-east","latencyMs":38}
                """.formatted(playerId);
    }
}
