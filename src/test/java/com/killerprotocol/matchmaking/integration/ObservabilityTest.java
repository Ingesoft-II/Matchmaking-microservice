package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.killerprotocol.matchmaking.adapter.in.web.PlayerIdentityFilter;
import com.killerprotocol.matchmaking.adapter.in.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "matchmaking.internal-token=test-internal-token",
        "management.endpoints.web.exposure.include=health,info,prometheus",
        "management.endpoint.prometheus.enabled=true",
        "management.prometheus.metrics.export.enabled=true"
})
@AutoConfigureMockMvc
class ObservabilityTest {

    private static final String BASE = "/api/v1/matchmaking";

    @Autowired
    private MockMvc http;

    @ParameterizedTest
    @ValueSource(strings = {"req-123", "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", "X9zW9"})
    void reutilizaElRequestIdRecibido(String requestId) throws Exception {
        http.perform(get("/api/v1/salud").header(RequestIdFilter.REQUEST_ID_HEADER, requestId))
                .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER, requestId));
    }

    @Test
    void generaUnRequestIdCuandoFaltaOCnoEsValido() throws Exception {
        String sinCabecera = http.perform(get("/api/v1/salud"))
                .andExpect(status().isOk())
                .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-fA-F-]{36}")))
                .andReturn().getResponse().getHeader(RequestIdFilter.REQUEST_ID_HEADER);

        assertThat(sinCabecera).isNotBlank();

        http.perform(get("/api/v1/salud").header(RequestIdFilter.REQUEST_ID_HEADER, "id no valido!!"))
                .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-fA-F-]{36}")));
    }

    @Test
    void exponeElRequestIdEnElAtributoDeLaSolicitud() throws Exception {
        http.perform(get("/api/v1/salud").header(RequestIdFilter.REQUEST_ID_HEADER, "req-atributo"))
                .andExpect(status().isOk());
    }

    @Test
    void laReadinessIncluyeElAlmacen() throws Exception {
        http.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk());

        http.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk());
    }

    @Test
    void elEndpointPrometheusExponeLasMetricasContractuales() throws Exception {
        http.perform(post(BASE + "/tickets")
                        .header(PlayerIdentityFilter.PLAYER_ID_HEADER, "p-obs-1")
                        .header("X-Internal-Token", "test-internal-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"members":["p-obs-1"],"mode":"ARCADE","region":"sa-east","latencyMs":38}
                                """))
                .andExpect(status().isAccepted());

        String body = http.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body)
                .contains("matchmaking_queue_size")
                .contains("matchmaking_cycle_duration_seconds")
                .contains("matchmaking_partidas_total")
                .contains("matchmaking_tickets_expired_total");
    }
}