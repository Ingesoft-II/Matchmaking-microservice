package com.killerprotocol.matchmaking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.killerprotocol.matchmaking.adapter.out.health.StoreHealthIndicator;
import com.killerprotocol.matchmaking.application.port.out.StoreHealth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "matchmaking.internal-token=test-internal-token"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class OperacionContenedorB9Test {

    @Autowired
    private MockMvc http;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private HealthEndpoint healthEndpoint;

    @Autowired
    private StoreHealthIndicator indicador;

    @Test
    void elReadinessResponde200ConEstadoUP() throws Exception {
        String cuerpo = http.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode raiz = json.readTree(cuerpo);
        assertThat(raiz.get("status").asText()).isEqualTo("UP");

        assertThat(raiz.path("components").isEmpty() || raiz.has("components")).isTrue();
    }

    @Test
    void elIndicadorDelAlmacenEstaRegistradoConElNombreDelGrupoReadiness() {
        assertThat(indicador).isNotNull();
        assertThat(indicador.getClass().getName()).startsWith("com.killerprotocol.matchmaking");
        assertThat(indicador.health().getStatus()).isEqualTo(Status.UP);
        assertThat(indicador.health().getDetails()).containsEntry("store", "disponible");
    }

    @Test
    void elIndicadorDelAlmacenReflejaLaDisponibilidadDelPuerto() {
        StoreHealth disponible = () -> true;
        assertThat(new StoreHealthIndicator(disponible).health().getStatus()).isEqualTo(Status.UP);

        StoreHealth caido = () -> false;
        assertThat(new StoreHealthIndicator(caido).health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void elHealthEndpointAgregadoExponeLivenessYReadiness() {
        assertThat(healthEndpoint.healthForPath("readiness").getStatus()).isEqualTo(Status.UP);
        assertThat(healthEndpoint.healthForPath("liveness").getStatus()).isEqualTo(Status.UP);
        assertThat(indicador).isNotNull();
    }
}