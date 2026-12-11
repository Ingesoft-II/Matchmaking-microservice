package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.domain.model.GameMode;

public record CycleSettings(int maxWaitSecRanked, int maxWaitSecArcade, int defaultRating,
                            boolean commitAtomico) {

    public CycleSettings {
        if (maxWaitSecRanked < 0 || maxWaitSecArcade < 0) {
            throw new IllegalArgumentException("Las esperas máximas no pueden ser negativas.");
        }
        if (defaultRating <= 0) {
            throw new IllegalArgumentException("El rating por defecto debe ser positivo.");
        }
    }

    public static CycleSettings disabled() {
        return new CycleSettings(0, 0, 1000, false);
    }

    public static CycleSettings full(int maxWaitSecRanked, int maxWaitSecArcade, int defaultRating) {
        return new CycleSettings(maxWaitSecRanked, maxWaitSecArcade, defaultRating, true);
    }

    public long maxWaitSec(GameMode mode) {
        return mode == GameMode.RANKED ? maxWaitSecRanked : maxWaitSecArcade;
    }
}