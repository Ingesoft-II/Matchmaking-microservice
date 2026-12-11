package com.killerprotocol.matchmaking.application.port.out;

import com.killerprotocol.matchmaking.domain.model.ServerInfo;

public interface ServerAllocator {

    ServerInfo allocate(String region);

    void release(ServerInfo server);
}
