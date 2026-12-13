package com.killerprotocol.matchmaking.domain.policy;

import com.killerprotocol.matchmaking.domain.model.GameMode;

public final class ConfigRatingPolicyFactory implements RatingPolicyFactory {

    private final PolicySettings settings;

    public ConfigRatingPolicyFactory(PolicySettings settings) {
        if (settings == null) {
            throw new IllegalArgumentException("Los parámetros de política no pueden ser nulos.");
        }
        this.settings = settings;
    }

    @Override
    public RatingPolicy create(GameMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("El modo de juego no puede ser nulo.");
        }
        return switch (mode) {
            case RANKED -> new RankedPolicy(settings.ranked().baseGap(), settings.ranked().growthPerSec());
            case ARCADE -> new ArcadePolicy(settings.arcade().maxLatencyMs());
        };
    }
}