package com.killerprotocol.matchmaking.domain.policy;

import com.killerprotocol.matchmaking.domain.model.GameMode;

public final class FixedRatingPolicyFactory implements RatingPolicyFactory {

    private static final int BASE_GAP = 100;
    private static final double GROWTH_PER_SEC = 2.0;
    private static final int MAX_LATENCY_MS = 120;

    @Override
    public RatingPolicy create(GameMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("El modo de juego no puede ser nulo.");
        }
        return switch (mode) {
            case RANKED -> new RankedPolicy(BASE_GAP, GROWTH_PER_SEC);
            case ARCADE -> new ArcadePolicy(MAX_LATENCY_MS);
        };
    }
}
