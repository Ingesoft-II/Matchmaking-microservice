package com.killerprotocol.matchmaking.adapter.out.orchestrator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.killerprotocol.matchmaking.adapter.in.web.InternalTokenFilter;
import com.killerprotocol.matchmaking.application.port.out.ServerAllocator;
import com.killerprotocol.matchmaking.domain.exception.NoServerAvailableException;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Component
@Profile({ "demo", "compose" })
public class OrchestratorHttp implements ServerAllocator {

    private static final Logger log = LoggerFactory.getLogger(OrchestratorHttp.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AllocateRequest(@JsonProperty("region") String region) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AllocateResponse(
            @JsonProperty("serverId") String serverId,
            @JsonProperty("host") String host,
            @JsonProperty("port") Integer port,
            @JsonProperty("token") String token) {
    }

    private final RestClient restClient;
    private final String internalToken;
    private final int maxAttempts;
    private final Duration initialBackoff;

    public OrchestratorHttp(
            @Value("${orchestrator.base-url:http://localhost:9092}") String baseUrl,
            @Value("${orchestrator.connect-timeout-ms:500}") int connectTimeoutMs,
            @Value("${orchestrator.read-timeout-ms:1500}") int readTimeoutMs,
            MatchmakingProperties properties) {
        this(baseUrl, connectTimeoutMs, readTimeoutMs, properties, Optional.empty());
    }

    @Autowired
    public OrchestratorHttp(
            @Value("${orchestrator.base-url:http://localhost:9092}") String baseUrl,
            @Value("${orchestrator.connect-timeout-ms:500}") int connectTimeoutMs,
            @Value("${orchestrator.read-timeout-ms:1500}") int readTimeoutMs,
            MatchmakingProperties properties,
            @Qualifier("orchestratorBaseUrl") Optional<String> orchestratorBaseUrl) {
        String urlEfectiva = orchestratorBaseUrl.filter(s -> !s.isBlank()).orElse(baseUrl);
        this.internalToken = properties.internalToken();
        this.maxAttempts = Math.max(1, properties.clients().maxAttempts());
        this.initialBackoff = properties.clientsInitialBackoff();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder()
                .baseUrl(urlEfectiva)
                .requestFactory(factory)
                .build();
    }

    @Override
    public ServerInfo allocate(String region) {
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("La región no puede estar vacía para asignar servidor.");
        }
        Duration backoff = initialBackoff;
        NoServerAvailableException ultimoError = null;

        for (int intento = 1; intento <= maxAttempts; intento++) {
            try {
                AllocateResponse body = restClient.post()
                        .uri("/api/v1/servers/allocate")
                        .header(InternalTokenFilter.INTERNAL_TOKEN_HEADER, internalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new AllocateRequest(region))
                        .retrieve()
                        .body(AllocateResponse.class);
                if (body == null || body.serverId() == null || body.serverId().isBlank()
                        || body.host() == null || body.host().isBlank()
                        || body.port() == null || body.port() <= 0
                        || body.token() == null || body.token().isBlank()) {
                    throw new IllegalStateException("Respuesta de asignación malformada del orquestador");
                }
                return new ServerInfo(body.serverId(), body.host(), body.port(), body.token());
            } catch (HttpServerErrorException e) {
                if (e.getStatusCode().value() == 503) {
                    throw new NoServerAvailableException(region);
                }
                ultimoError = new NoServerAvailableException(region);
                ultimoError.initCause(e);
                log.warn("Orquestador no disponible al asignar servidor para {} (intento {}/{}): {}",
                        region, intento, maxAttempts, e.getMessage());
            } catch (ResourceAccessException e) {
                ultimoError = new NoServerAvailableException(region);
                ultimoError.initCause(e);
                log.warn("Error de red contra el orquestador al asignar servidor para {} (intento {}/{}): {}",
                        region, intento, maxAttempts, e.getMessage());
            } catch (IllegalStateException e) {
                ultimoError = new NoServerAvailableException(region);
                ultimoError.initCause(e);
                log.warn("Orquestador respondió algo inesperado para {} (intento {}/{}): {}",
                        region, intento, maxAttempts, e.getMessage());
            }

            if (intento < maxAttempts) {
                try {
                    Thread.sleep(backoff.toMillis());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                backoff = backoff.multipliedBy(2);
            }
        }
        throw ultimoError != null
                ? ultimoError
                : new NoServerAvailableException(region);
    }

    @Override
    public void release(ServerInfo server) {
        if (server == null) {
            return;
        }
        try {
            restClient.delete()
                    .uri("/api/v1/servers/{serverId}/reservation", server.serverId())
                    .header(InternalTokenFilter.INTERNAL_TOKEN_HEADER, internalToken)
                    .retrieve()
                    .toBodilessEntity();
            log.debug("Reserva {} liberada en el orquestador.", server.serverId());
        } catch (HttpClientErrorException | HttpServerErrorException | ResourceAccessException e) {
            log.warn("No se pudo liberar la reserva {}: {}", server.serverId(), e.getMessage());
        }
    }

}