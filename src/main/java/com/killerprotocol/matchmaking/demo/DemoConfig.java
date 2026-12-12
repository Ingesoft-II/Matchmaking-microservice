package com.killerprotocol.matchmaking.demo;

import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("demo")
public class DemoConfig {

    private StubServers stubServers;

    @Bean
    public StubServers stubServers() {
        stubServers = new StubServers(9091, 9092);
        stubServers.start();
        return stubServers;
    }

    @Bean
    public String progresoBaseUrl(StubServers stubServers) {
        return stubServers.progresoUrl();
    }

    @Bean
    public String orchestratorBaseUrl(StubServers stubServers) {
        return stubServers.orquestadorUrl();
    }

    @PreDestroy
    public void detenerStubs() {
        if (stubServers != null) {
            stubServers.stop();
        }
    }
}