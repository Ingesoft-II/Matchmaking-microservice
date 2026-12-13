package com.killerprotocol.matchmaking.adapter.out.progress;

import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class CachedRatingProvider implements RatingProvider {
    private record Entry(int rating, Instant expiresAt) { }
    private final RatingProvider delegate;
    private final Duration ttl;
    private final ConcurrentMap<PlayerId, Entry> cache = new ConcurrentHashMap<>();
    private final MeterRegistry metrics;
    private final Clock clock;

    @Autowired
    public CachedRatingProvider(RatingProvider delegate, MatchmakingProperties properties,
                                MeterRegistry metrics) {
        this(delegate, properties, metrics, Clock.systemUTC());
    }

    public CachedRatingProvider(RatingProvider delegate, MatchmakingProperties properties,
                                MeterRegistry metrics, Clock clock) {
        this.delegate = delegate;
        this.ttl = Duration.ofSeconds(Math.max(0, properties.rating().cacheTtlSec()));
        this.metrics = metrics;
        this.clock = clock;
    }

    public int tamanioCache() {
        return cache.size();
    }

    @Override
    public int ratingOf(PlayerId playerId) {
        Instant now = clock.instant();
        Entry entry = cache.get(playerId);
        if (entry != null && now.isBefore(entry.expiresAt())) {
            metrics.counter("matchmaking.ratings.cache.hit").increment();
            return entry.rating();
        }
        metrics.counter("matchmaking.ratings.cache.miss").increment();
        try {
            int rating = delegate.ratingOf(playerId);
            cache.put(playerId, new Entry(rating, now.plus(ttl)));
            return rating;
        } catch (Exception e) {
            if (entry != null) {
                return entry.rating();
            }
            throw e;
        }
    }
}
