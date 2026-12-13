package com.killerprotocol.matchmaking.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PropertiesBindingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropiedadesConfig.class);

    @Test
    void aplicaLosValoresPorDefectoDocumentados() {
        runner.run(context -> {
            MatchmakingProperties properties = context.getBean(MatchmakingProperties.class);

            assertThat(properties.port()).isEqualTo(8082);
            assertThat(properties.internalToken()).isEmpty();
            assertThat(properties.cycleDelayMs()).isEqualTo(2000L);
            assertThat(properties.regionDefault()).isEqualTo("sa-east");
            assertThat(properties.partidaTtlHours()).isEqualTo(3);
            assertThat(properties.cycle().full()).isFalse();
            assertThat(properties.maxWaitSec().ranked()).isEqualTo(300);
            assertThat(properties.maxWaitSec().arcade()).isEqualTo(120);
            assertThat(properties.maps().ranked()).containsExactly("Bunker", "Refinery", "Terminal");
            assertThat(properties.maps().arcade()).containsExactly("Arena", "Docks");
            assertThat(properties.rating().defaultRating()).isEqualTo(1000);
            assertThat(properties.rating().cacheTtlSec()).isEqualTo(60L);
            assertThat(properties.policy().ranked().baseGap()).isEqualTo(100);
            assertThat(properties.policy().ranked().growthPerSec()).isEqualTo(2.0);
            assertThat(properties.policy().arcade().maxLatencyMs()).isEqualTo(120);
            assertThat(properties.events().broker()).isEqualTo("memory");
            assertThat(properties.events().maxAttempts()).isEqualTo(3);
            assertThat(properties.events().initialBackoffMs()).isEqualTo(200L);
            assertThat(properties.events().rabbit().publisherConfirms()).isFalse();
            assertThat(properties.clients().maxAttempts()).isEqualTo(3);
            assertThat(properties.clients().initialBackoffMs()).isEqualTo(100L);
        });
    }

    @Test
    void sobrescribeLosValoresDesdeElEntorno() {
        runner.withPropertyValues(
                        "matchmaking.port=9090",
                        "matchmaking.internal-token=token-prueba",
                        "matchmaking.cycle-delay-ms=500",
                        "matchmaking.cycle.full=true",
                        "matchmaking.max-wait-sec.ranked=45",
                        "matchmaking.max-wait-sec.arcade=20",
                        "matchmaking.maps.ranked[0]=Hangar",
                        "matchmaking.rating.default-rating=1500",
                        "matchmaking.rating.cache-ttl-sec=5",
                        "matchmaking.policy.ranked.base-gap=50",
                        "matchmaking.policy.arcade.max-latency-ms=80",
                        "matchmaking.events.broker=rabbit",
                        "matchmaking.events.rabbit.publisher-confirms=true",
                        "matchmaking.clients.max-attempts=5",
                        "matchmaking.region-default=us-east")
                .run(context -> {
                    MatchmakingProperties properties = context.getBean(MatchmakingProperties.class);

                    assertThat(properties.port()).isEqualTo(9090);
                    assertThat(properties.internalToken()).isEqualTo("token-prueba");
                    assertThat(properties.cycleDelayMs()).isEqualTo(500L);
                    assertThat(properties.regionDefault()).isEqualTo("us-east");
                    assertThat(properties.cycle().full()).isTrue();
                    assertThat(properties.maxWaitSec())
                            .isEqualTo(new MatchmakingProperties.MaxWaitProperties(45, 20));
                    assertThat(properties.maps().ranked()).startsWith("Hangar");
                    assertThat(properties.rating().defaultRating()).isEqualTo(1500);
                    assertThat(properties.rating().cacheTtlSec()).isEqualTo(5L);
                    assertThat(properties.policy().ranked().baseGap()).isEqualTo(50);
                    assertThat(properties.policy().arcade().maxLatencyMs()).isEqualTo(80);
                    assertThat(properties.events().broker()).isEqualTo("rabbit");
                    assertThat(properties.events().rabbit().publisherConfirms()).isTrue();
                    assertThat(properties.clients().maxAttempts()).isEqualTo(5);
                });
    }

    @Test
    void derivaLasDuracionesDeBackoffDesdeLosBackoffIniciales() {
        runner.withPropertyValues("matchmaking.events.initial-backoff-ms=250")
                .run(context -> {
                    MatchmakingProperties properties = context.getBean(MatchmakingProperties.class);

                    assertThat(properties.eventsInitialBackoff()).hasMillis(250L);
                    assertThat(properties.clientsInitialBackoff()).hasMillis(100L);
                });
    }

    @Test
    void enlazaLosOrigenesCorsPorDefecto() {
        runner.run(context -> assertThat(context.getBean(SecurityProperties.class).cors().allowedOrigins())
                .contains("http://localhost:8082", "http://localhost:3000",
                        "https://client.killerprotocol.com"));
    }

    @Test
    void sobrescribeLosOrigenesCorsDesdeElEntorno() {
        runner.withPropertyValues("security.cors.allowed-origins=https://a.example,https://b.example")
                .run(context -> assertThat(context.getBean(SecurityProperties.class).cors().allowedOrigins())
                        .containsExactly("https://a.example", "https://b.example"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({MatchmakingProperties.class, SecurityProperties.class})
    static class PropiedadesConfig {
    }
}