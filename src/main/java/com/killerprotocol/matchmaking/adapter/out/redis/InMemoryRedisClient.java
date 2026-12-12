package com.killerprotocol.matchmaking.adapter.out.redis;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!compose")
public class InMemoryRedisClient implements RedisClient {

    private record Valor(String texto, Instant expira) {
        boolean vivo(Instant ahora) {
            return expira == null || ahora.isBefore(expira);
        }
    }

    private final ConcurrentMap<String, ConcurrentMap<String, String>> hashes = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConcurrentMap<String, Double>> zsets = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Set<String>> sets = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Valor> strings = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    @Override
    public Map<String, String> hset(String key, Map<String, String> campos) {
        lock.writeLock().lock();
        try {
            ConcurrentMap<String, String> hash = hashes.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
            Map<String, String> sobrescritos = new HashMap<>();
            campos.forEach((campo, valor) -> {
                String anterior = hash.put(campo, valor);
                if (anterior != null) {
                    sobrescritos.put(campo, anterior);
                }
            });
            return sobrescritos;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public Map<String, String> hgetAll(String key) {
        lock.readLock().lock();
        try {
            ConcurrentMap<String, String> hash = hashes.get(key);
            return hash == null ? Map.of() : Map.copyOf(hash);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public boolean del(String key) {
        lock.writeLock().lock();
        try {
            boolean borrado = false;
            borrado |= hashes.remove(key) != null;
            borrado |= zsets.remove(key) != null;
            borrado |= sets.remove(key) != null;
            borrado |= strings.remove(key) != null;
            return borrado;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public boolean exists(String key) {
        lock.readLock().lock();
        try {
            Instant ahora = Instant.now();
            return hashes.containsKey(key)
                    || zsets.containsKey(key)
                    || sets.containsKey(key)
                    || vivo(strings.get(key), ahora);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public void expire(String key, Duration ttl) {
        lock.writeLock().lock();
        try {
            Instant expira = Instant.now().plus(ttl);
            strings.computeIfPresent(key, (k, v) -> new Valor(v.texto(), expira));
            hashes.computeIfPresent(key, (k, v) -> v);
            zsets.computeIfPresent(key, (k, v) -> v);
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public void zadd(String key, double score, String member) {
        lock.writeLock().lock();
        try {
            zsets.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(member, score);
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public long zrem(String key, String... members) {
        lock.writeLock().lock();
        try {
            ConcurrentMap<String, Double> zset = zsets.get(key);
            if (zset == null) {
                return 0;
            }
            long eliminados = 0;
            for (String member : members) {
                if (zset.remove(member) != null) {
                    eliminados++;
                }
            }
            return eliminados;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public List<String> zrangeByScore(String key, double min, double max) {
        lock.readLock().lock();
        try {
            ConcurrentMap<String, Double> zset = zsets.get(key);
            if (zset == null) {
                return List.of();
            }
            return zset.entrySet().stream()
                    .filter(e -> e.getValue() >= min && e.getValue() <= max)
                    .sorted(Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue)
                            .thenComparing(Map.Entry::getKey))
                    .map(Map.Entry::getKey)
                    .toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public void set(String key, String value, Duration ttl) {
        lock.writeLock().lock();
        try {
            strings.put(key, new Valor(value, ttl == null ? null : Instant.now().plus(ttl)));
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public String get(String key) {
        lock.readLock().lock();
        try {
            Valor valor = strings.get(key);
            return valor != null && valor.vivo(Instant.now()) ? valor.texto() : null;
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public void sadd(String key, String... members) {
        lock.writeLock().lock();
        try {
            sets.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet())
                    .addAll(List.of(members));
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public Set<String> smembers(String key) {
        lock.readLock().lock();
        try {
            Set<String> members = sets.get(key);
            return members == null ? Set.of() : new LinkedHashSet<>(members);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public long srem(String key, String... members) {
        lock.writeLock().lock();
        try {
            Set<String> set = sets.get(key);
            if (set == null) {
                return 0;
            }
            long eliminados = 0;
            for (String member : members) {
                if (set.remove(member)) {
                    eliminados++;
                }
            }
            return eliminados;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public Object ejecutarScript(String script, List<String> claves, List<String> argumentos) {
        throw new UnsupportedOperationException(
                "InMemoryRedisClient no soporta scripts Lua; use SpringRedisClient (perfil compose).");
    }

    private boolean vivo(Valor valor, Instant ahora) {
        return valor != null && valor.vivo(ahora);
    }

    /** Limpia el estado; usado por las pruebas. */
    public void limpiar() {
        lock.writeLock().lock();
        try {
            hashes.clear();
            zsets.clear();
            sets.clear();
            strings.clear();
        } finally {
            lock.writeLock().unlock();
        }
    }
}