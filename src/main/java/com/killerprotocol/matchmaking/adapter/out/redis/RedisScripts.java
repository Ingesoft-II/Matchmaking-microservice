package com.killerprotocol.matchmaking.adapter.out.redis;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class RedisScripts {

    public static final String RUTA_COMMIT_MATCH = "/redis/commit-match.lua";
    public static final String RUTA_RELEASE_PARTIDA = "/redis/release-partida.lua";

    private RedisScripts() {
    }

    public static String cargar(String ruta) {
        try (InputStream in = RedisScripts.class.getResourceAsStream(ruta)) {
            if (in == null) {
                throw new IllegalStateException("No se encontró el script Lua: " + ruta);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el script Lua " + ruta, e);
        }
    }

    public static String commitMatch() {
        return cargar(RUTA_COMMIT_MATCH);
    }

    public static String releasePartida() {
        return cargar(RUTA_RELEASE_PARTIDA);
    }
}