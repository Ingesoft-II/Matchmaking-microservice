package com.killerprotocol.matchmaking;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.LoginUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

@SpringBootTest
class MatchmakingApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
        assertThat(context).isNotNull();
        assertThat(context.getBean(FindMatchUseCase.class)).isNotNull();
        assertThat(context.getBean(LoginUseCase.class)).isNotNull();
    }
}
