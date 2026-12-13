package com.killerprotocol.matchmaking.adapter.out.progress;

import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

public class MeteredRatingProvider implements RatingProvider {

    private final RatingProvider delegate;
    private final ConcurrentMap<PlayerId, AtomicLong> llamadasPorJugador = new ConcurrentHashMap<>();
    private final AtomicLong totalLlamadas = new AtomicLong();

    public MeteredRatingProvider(RatingProvider delegate) {
        this.delegate = delegate;
    }

    @Override
    public int ratingOf(PlayerId playerId) {
        totalLlamadas.incrementAndGet();
        llamadasPorJugador
                .computeIfAbsent(playerId, k -> new AtomicLong())
                .incrementAndGet();
        return delegate.ratingOf(playerId);
    }

    public long totalLlamadas() {
        return totalLlamadas.get();
    }

    public long llamadasDe(PlayerId playerId) {
        AtomicLong contador = llamadasPorJugador.get(playerId);
        return contador == null ? 0 : contador.get();
    }

    public void reiniciar() {
        llamadasPorJugador.clear();
        totalLlamadas.set(0);
    }
}