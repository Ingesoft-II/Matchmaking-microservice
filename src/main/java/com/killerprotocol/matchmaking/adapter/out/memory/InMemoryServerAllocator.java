package com.killerprotocol.matchmaking.adapter.out.memory;

import com.killerprotocol.matchmaking.application.port.out.ServerAllocator;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!demo & !compose")
public class InMemoryServerAllocator implements ServerAllocator {

    private final AtomicInteger contador = new AtomicInteger();
    private final List<ServerInfo> liberados = new CopyOnWriteArrayList<>();

    @Override
    public ServerInfo allocate(String region) {
        int n = contador.incrementAndGet();
        return new ServerInfo("gs-" + n, "10.0.3." + n, 27015, "token-" + region + "-" + n);
    }

    @Override
    public void release(ServerInfo server) {
        liberados.add(server);
    }

    public List<ServerInfo> liberados() {
        return List.copyOf(liberados);
    }
}
