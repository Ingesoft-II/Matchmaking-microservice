package com.killerprotocol.matchmaking.domain.policy;

import com.killerprotocol.matchmaking.domain.model.GameMode;

public interface RatingPolicyFactory {

    RatingPolicy create(GameMode mode);
}
