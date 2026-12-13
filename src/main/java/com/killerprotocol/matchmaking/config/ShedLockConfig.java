package com.killerprotocol.matchmaking.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@Configuration
@Profile("compose")
@EnableSchedulerLock(defaultLockAtMostFor = "${matchmaking.lock.lock-at-most-for:10s}")
public class ShedLockConfig {

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory connectionFactory,
                                     MatchmakingProperties properties) {
        return new RedisLockProvider(connectionFactory, properties.lock().name());
    }
}