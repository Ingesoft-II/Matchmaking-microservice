package com.killerprotocol.matchmaking.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.killerprotocol.matchmaking.adapter.out.redis.InMemoryRedisClient;
import com.killerprotocol.matchmaking.adapter.out.redis.RedisStore;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;

class RedisStoreContractTest extends MatchmakingStoreContract {

    @Override
    protected MatchmakingStore crearStore() {
        ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
        return new RedisStore(new InMemoryRedisClient(), json, 300, 3);
    }
}