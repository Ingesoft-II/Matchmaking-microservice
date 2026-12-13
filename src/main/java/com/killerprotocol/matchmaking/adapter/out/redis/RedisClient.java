package com.killerprotocol.matchmaking.adapter.out.redis;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface RedisClient {

    // -- hash ----------------------------------------------------------------

    Map<String, String> hset(String key, Map<String, String> campos);

    Map<String, String> hgetAll(String key);

    boolean del(String key);

    boolean exists(String key);

    void expire(String key, Duration ttl);

    // -- sorted set ----------------------------------------------------------

    void zadd(String key, double score, String member);

    long zrem(String key, String... members);

    List<String> zrangeByScore(String key, double min, double max);

    // -- string --------------------------------------------------------------

    void set(String key, String value, Duration ttl);

    String get(String key);

    // -- set -----------------------------------------------------------------

    void sadd(String key, String... members);

    Set<String> smembers(String key);

    long srem(String key, String... members);

    // -- concurrencia (Perfil Extendido) -------------------------------------

    Object ejecutarScript(String script, List<String> claves, List<String> argumentos);
}