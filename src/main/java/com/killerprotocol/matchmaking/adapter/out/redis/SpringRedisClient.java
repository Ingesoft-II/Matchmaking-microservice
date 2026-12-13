package com.killerprotocol.matchmaking.adapter.out.redis;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
@Profile("compose")
public class SpringRedisClient implements RedisClient {

    private static final Logger log = LoggerFactory.getLogger(SpringRedisClient.class);

    private final StringRedisTemplate redis;
    private final RedisScript<Long> commitMatchScript;
    private final RedisScript<Long> releasePartidaScript;

    public SpringRedisClient(StringRedisTemplate redis) {
        this.redis = redis;
        this.commitMatchScript = script(RedisScripts.RUTA_COMMIT_MATCH);
        this.releasePartidaScript = script(RedisScripts.RUTA_RELEASE_PARTIDA);
    }

    private static RedisScript<Long> script(String ruta) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(ruta));
        script.setResultType(Long.class);
        return script;
    }

    @Override
    public Map<String, String> hset(String key, Map<String, String> campos) {
        Map<String, String> sobrescritos = new HashMap<>();
        redis.opsForHash().entries(key).forEach((campo, valor) -> {
            if (campos.containsKey(String.valueOf(campo))) {
                sobrescritos.put(String.valueOf(campo), String.valueOf(valor));
            }
        });
        Map<Object, Object> camposTipados = new HashMap<>(campos);
        redis.opsForHash().putAll(key, camposTipados);
        return sobrescritos;
    }

    @Override
    public Map<String, String> hgetAll(String key) {
        Map<Object, Object> entries = redis.opsForHash().entries(key);
        Map<String, String> resultado = new HashMap<>();
        entries.forEach((campo, valor) -> resultado.put(String.valueOf(campo), String.valueOf(valor)));
        return resultado;
    }

    @Override
    public boolean del(String key) {
        return Boolean.TRUE.equals(redis.delete(key));
    }

    @Override
    public boolean exists(String key) {
        return Boolean.TRUE.equals(redis.hasKey(key));
    }

    @Override
    public void expire(String key, Duration ttl) {
        redis.expire(key, ttl);
    }

    @Override
    public void zadd(String key, double score, String member) {
        redis.opsForZSet().add(key, member, score);
    }

    @Override
    public long zrem(String key, String... members) {
        Long eliminados = redis.opsForZSet().remove(key, (Object[]) members);
        return eliminados == null ? 0 : eliminados;
    }

    @Override
    public List<String> zrangeByScore(String key, double min, double max) {
        Set<String> miembros = redis.opsForZSet().rangeByScore(key, min, max);
        return miembros == null ? List.of() : List.copyOf(miembros);
    }

    @Override
    public void set(String key, String value, Duration ttl) {
        if (ttl == null) {
            redis.opsForValue().set(key, value);
            return;
        }
        redis.opsForValue().set(key, value, ttl);
    }

    @Override
    public String get(String key) {
        return redis.opsForValue().get(key);
    }

    @Override
    public void sadd(String key, String... members) {
        redis.opsForSet().add(key, members);
    }

    @Override
    public Set<String> smembers(String key) {
        Set<String> members = redis.opsForSet().members(key);
        return members == null ? Set.of() : new LinkedHashSet<>(members);
    }

    @Override
    public long srem(String key, String... members) {
        Long eliminados = redis.opsForSet().remove(key, (Object[]) members);
        return eliminados == null ? 0 : eliminados;
    }

    @Override
    public Object ejecutarScript(String script, List<String> claves, List<String> argumentos) {
        DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>(script, Long.class);
        Long resultado = redis.execute(redisScript, claves, argumentos.toArray());
        log.debug("Script Lua ejecutado con {} claves y {} argumentos.", claves.size(), argumentos.size());
        return resultado;
    }

    /** Ejecuta el script de {@code commitMatch} de forma atómica. */
    public boolean commitMatch(List<String> claves, List<String> argumentos) {
        Long resultado = redis.execute(commitMatchScript, claves, argumentos.toArray());
        return resultado != null && resultado == 1L;
    }

    /** Ejecuta el script de {@code releasePartida} de forma idempotente. */
    public boolean releasePartida(List<String> claves, List<String> argumentos) {
        Long resultado = redis.execute(releasePartidaScript, claves, argumentos.toArray());
        return resultado != null && resultado == 1L;
    }

    /** Claves que el script de commit toca: partida, tickets y cola del modo. */
    public static List<String> clavesCommitMatch(String clavePartida, List<String> clavesTicket,
                                                 String claveCola) {
        List<String> claves = new ArrayList<>();
        claves.add(clavePartida);
        claves.addAll(clavesTicket);
        claves.add(claveCola);
        return Collections.unmodifiableList(claves);
    }
}