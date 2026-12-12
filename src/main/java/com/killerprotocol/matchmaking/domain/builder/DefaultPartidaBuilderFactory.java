package com.killerprotocol.matchmaking.domain.builder;

import com.killerprotocol.matchmaking.domain.model.GameMode;

public class DefaultPartidaBuilderFactory implements PartidaBuilderFactory {
    @Override
    public PartidaBuilder create(GameMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("El modo de juego es obligatorio.");
        }
        return switch (mode) {
            case RANKED -> new PartidaClasificatoriaBuilder();
            case ARCADE -> new PartidaArcadeBuilder();
        };
    }
}
