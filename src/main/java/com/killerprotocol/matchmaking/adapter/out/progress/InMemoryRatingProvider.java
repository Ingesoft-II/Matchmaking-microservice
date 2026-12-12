package com.killerprotocol.matchmaking.adapter.out.progress;

import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.config.MatchmakingProperties;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!demo & !compose")
public class InMemoryRatingProvider implements RatingProvider {
    private final int defaultRating;
    public InMemoryRatingProvider(MatchmakingProperties properties) {
        this.defaultRating = properties.rating().defaultRating();
    }
    @Override public int ratingOf(PlayerId playerId) { return defaultRating; }
}
