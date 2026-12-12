package com.killerprotocol.matchmaking.adapter.out.progress;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.exception.RatingUnavailableException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Component
@Profile("demo")
public class ProgressClient implements RatingProvider {

    private static final Logger log = LoggerFactory.getLogger(ProgressClient.class);

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RatingResponse(
            @JsonProperty("playerId") String playerId,
            @JsonProperty("rating") Integer rating) {
    }

    private final RestClient restClient;
    private final String internalToken;
    private final int defaultRating;
    private final int maxAttempts;
    private final Duration initialBackoff;

    public ProgressClient(
            @Value("${progress.base-url:http://localhost:9091}") String baseUrl,
            @Value("${progress.connect-timeout-ms:500}") int connectTimeoutMs,
            @Value("${progress.read-timeout-ms:1500}") int readTimeoutMs,
            @Value("${matchmaking.internal-token:}") String internalToken,
            @Value("${matchmaking.rating.default:1000}") int defaultRating,
            @Value("${matchmaking.clients.max-attempts:3}") int maxAttempts,
            @Value("${matchmaking.clients.initial-backoff-ms:100}") long initialBackoffMs) {
        this.internalToken = internalToken;
        this.defaultRating = defaultRating;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialBackoff = Duration.ofMillis(initialBackoffMs);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public int ratingOf(PlayerId playerId) {
        if (playerId == null || playerId.value() == null || playerId.value().isBlank()) {
            throw new IllegalArgumentException("El jugador no puede ser nulo para consultar su rating.");
        }
        Duration backoff = initialBackoff;
        RatingUnavailableException ultimoError = null;

        for (int intento = 1; intento <= maxAttempts; intento++) {
            try {
                RatingResponse body = restClient.get()
                        .uri("/api/v1/players/{playerId}/rating", playerId.value())
                        .header(INTERNAL_TOKEN_HEADER, internalToken)
                        .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                        .retrieve()
                        .body(RatingResponse.class);
                if (body == null || body.rating() == null || body.rating() <= 0) {
                    throw new RatingUnavailableException(playerId.value(), "respuesta sin rating válido");
                }
                return body.rating();
            } catch (HttpClientErrorException.NotFound e) {
                log.debug("Jugador {} desconocido en Progreso; se usa rating por defecto {}",
                        playerId.value(), defaultRating);
                return defaultRating;
            } catch (HttpServerErrorException | ResourceAccessException e) {
                ultimoError = new RatingUnavailableException(playerId.value(),
                        "Progreso no disponible (intento " + intento + "/" + maxAttempts + ")", e);
                log.warn("Progreso no disponible para el jugador {} (intento {}/{}): {}",
                        playerId.value(), intento, maxAttempts, e.getMessage());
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
                : new RatingUnavailableException(playerId.value(), "sin respuesta de Progreso");
    }
}