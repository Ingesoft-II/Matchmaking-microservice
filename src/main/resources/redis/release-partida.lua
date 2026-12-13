-- Cierre de partida: libera a los jugadores de una partida terminada.
--
-- Claves:
--   [1]        mm:partida:{partidaId}
--   [2..n-1]   mm:player:{jugador}:partida   (una por jugador liberado)
--   [n]        mm:partida:{partidaId}:terminada
--
-- ARGV: [1] partidaId, [2] ttl (segundos)
local clavePartida = KEYS[1]
local partidaId = ARGV[1]
local ttl = tonumber(ARGV[2])

-- 1) Borra la relación jugador -> partida activa (mm:player:*:partida).
for i = 2, #KEYS - 1 do
    redis.call('DEL', KEYS[i])
end

-- 2) Marca la partida como terminada (trazabilidad; conserva el TTL).
local claveTerminada = clavePartida .. ':terminada'
redis.call('SET', claveTerminada, '1')
if ttl and ttl > 0 then
    redis.call('EXPIRE', claveTerminada, ttl)
end

return 1
