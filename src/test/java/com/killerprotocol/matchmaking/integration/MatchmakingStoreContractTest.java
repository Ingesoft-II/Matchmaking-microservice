package com.killerprotocol.matchmaking.integration;

import com.killerprotocol.matchmaking.adapter.out.memory.InMemoryMatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;

class MatchmakingStoreContractTest extends MatchmakingStoreContract {

    @Override
    protected MatchmakingStore crearStore() {
        return new InMemoryMatchmakingStore();
    }
}