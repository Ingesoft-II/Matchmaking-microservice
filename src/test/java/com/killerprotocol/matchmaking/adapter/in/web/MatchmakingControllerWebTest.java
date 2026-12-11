package com.killerprotocol.matchmaking.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.in.ReconnectUseCase;
import com.killerprotocol.matchmaking.config.SecurityConfig;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.TicketConflictException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.exception.TransicionInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Team;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = MatchmakingController.class)
@Import({SecurityConfig.class, ApiExceptionHandler.class, PlayerIdentityFilter.class,
        InternalTokenFilter.class, RequestIdFilter.class})
class MatchmakingControllerWebTest {

    private static final String BASE = "/api/v1/matchmaking";
    private static final String PLAYER_HEADER = "X-Player-Id";
    private static final String PLAYER_ID = "p-1";

    @Autowired
    private MockMvc http;

    @Autowired
    private ObjectMapper json;

    @MockitoBean
    private FindMatchUseCase findMatch;

    @MockitoBean
    private GetTicketUseCase getTicket;

    @MockitoBean
    private CancelUseCase cancel;

    @MockitoBean
    private ReconnectUseCase reconnect;

    private Ticket ticketWaiting;

    @BeforeEach
    void setUp() {
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId(PLAYER_ID)));
        ticketWaiting = new Ticket(new TicketId("t-1"), party, GameMode.RANKED, "sa-east", 38,
                Instant.parse("2026-12-11T10:00:00Z"));
    }

    @Test
    void postTicketsSinIdentidadDevuelve401ProblemJson() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1"],"mode":"RANKED","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/identidad-requerida"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void postTicketsDevuelve202ConTicketWaiting() throws Exception {
        when(findMatch.findMatch(any(Party.class), eq(GameMode.RANKED), eq("sa-east"), eq(38)))
                .thenReturn(ticketWaiting);

        http.perform(post(BASE + "/tickets")
                        .header(PLAYER_HEADER, PLAYER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1"],"mode":"RANKED","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.ticketId").value("t-1"))
                .andExpect(jsonPath("$.state").value("WAITING"))
                .andExpect(jsonPath("$.mode").value("RANKED"))
                .andExpect(jsonPath("$.region").value("sa-east"))
                .andExpect(jsonPath("$.partidaId").doesNotExist())
                .andExpect(jsonPath("$.server").doesNotExist());
    }

    @Test
    void postTicketsConRegionInvalidaDevuelve400ProblemJson() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header(PLAYER_HEADER, PLAYER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-1"],"mode":"RANKED","region":"mars","latencyMs":38}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").isString())
                .andExpect(jsonPath("$.title").isString())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void postTicketsSinMembersDevuelve400ProblemJson() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header(PLAYER_HEADER, PLAYER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":[],"mode":"RANKED","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void getTicketExistenteDevuelve200() throws Exception {
        when(getTicket.get(new TicketId("t-1"))).thenReturn(ticketWaiting);

        http.perform(get(BASE + "/tickets/t-1").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value("t-1"))
                .andExpect(jsonPath("$.state").value("WAITING"));
    }

    @Test
    void getTicketInexistenteDevuelve404ProblemJson() throws Exception {
        when(getTicket.get(new TicketId("nope"))).thenThrow(new TicketNoEncontradoException("nope"));

        http.perform(get(BASE + "/tickets/nope").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/ticket-no-encontrado"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void getTicketAjenoDevuelve403ProblemJson() throws Exception {
        when(getTicket.get(new TicketId("t-1"))).thenThrow(new AccesoDenegadoException("Ticket ajeno"));

        http.perform(get(BASE + "/tickets/t-1").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/acceso-denegado"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void deleteTicketWaitingDevuelve204() throws Exception {
        http.perform(delete(BASE + "/tickets/t-1").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteTicketInexistenteDevuelve404ProblemJson() throws Exception {
        doThrow(new TicketNoEncontradoException("nope")).when(cancel).cancel(new TicketId("nope"));

        http.perform(delete(BASE + "/tickets/nope").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void deleteTicketYaEmparejadoDevuelve409ProblemJson() throws Exception {
        doThrow(new TransicionInvalidaException("MATCHED", "cancelar")).when(cancel).cancel(new TicketId("t-2"));

        http.perform(delete(BASE + "/tickets/t-2").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/conflicto-de-estado"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void deleteTicketConConflictoDeVersionDevuelve409ProblemJson() throws Exception {
        doThrow(new TicketConflictException("Versión desactualizada")).when(cancel).cancel(new TicketId("t-1"));

        http.perform(delete(BASE + "/tickets/t-1").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void deleteTicketAjenoDevuelve403ProblemJson() throws Exception {
        doThrow(new AccesoDenegadoException("Ticket ajeno")).when(cancel).cancel(new TicketId("t-1"));

        http.perform(delete(BASE + "/tickets/t-1").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void activeMatchConPartidaDevuelve200() throws Exception {
        Partida partida = new Partida(new PartidaId("m-77"), GameMode.RANKED, "Bunker", "sa-east",
                "memory://sa-east/ranked/1",
                new Team(List.of(new PlayerId("p-1"), new PlayerId("p-2"), new PlayerId("p-3"),
                        new PlayerId("p-4"), new PlayerId("p-5"))),
                new Team(List.of(new PlayerId("p-6"), new PlayerId("p-7"), new PlayerId("p-8"),
                        new PlayerId("p-9"), new PlayerId("p-10"))),
                Instant.parse("2026-12-11T10:00:00Z"));
        when(reconnect.reconnect(new PlayerId(PLAYER_ID))).thenReturn(Optional.of(partida));

        http.perform(get(BASE + "/players/me/active-match").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partidaId").value("m-77"))
                .andExpect(jsonPath("$.mode").value("RANKED"))
                .andExpect(jsonPath("$.map").value("Bunker"))
                .andExpect(jsonPath("$.teamA").isArray())
                .andExpect(jsonPath("$.teamB").isArray());
    }

    @Test
    void activeMatchSinPartidaDevuelve404ProblemJson() throws Exception {
        when(reconnect.reconnect(new PlayerId(PLAYER_ID))).thenReturn(Optional.empty());

        http.perform(get(BASE + "/players/me/active-match").header(PLAYER_HEADER, PLAYER_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://killerprotocol.dev/problems/partida-no-activa"))
                .andExpect(jsonPath("$.status").value(404));
    }
}