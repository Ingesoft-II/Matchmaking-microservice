local clavePartida = KEYS[1]
local claveCola = KEYS[#KEYS]
local partidaId = ARGV[1]
local jsonPartida = ARGV[3]
local ttlPartida = tonumber(ARGV[4])

-- Fase 1: verificación.
for i = 2, #KEYS - 1 do
    local claveTicket = KEYS[i]
    local offset = 5 + (i - 2) * 3
    local versionEsperada = tonumber(ARGV[offset + 1])
    local estado = redis.call('HGET', claveTicket, 'state')
    local versionActual = tonumber(redis.call('HGET', claveTicket, 'version') or '0')
    if estado ~= 'WAITING' or versionActual ~= versionEsperada then
        return 0
    end
end

-- Fase 2: escritura atómica.
for i = 2, #KEYS - 1 do
    local claveTicket = KEYS[i]
    local offset = 5 + (i - 2) * 3
    local ticketId = ARGV[offset]
    local versionEsperada = tonumber(ARGV[offset + 1])
    local versionNueva = versionEsperada + 1
    local miembros = ARGV[offset + 2]

    redis.call('HSET', claveTicket, 'state', 'MATCHED', 'partidaId', partidaId, 'version', versionNueva)
    redis.call('ZREM', claveCola, ticketId)

    if miembros and miembros ~= '' then
        for miembro in string.gmatch(miembros, '([^,]+)') do
            local claveJugador = 'mm:player:' .. miembro .. ':partida'
            redis.call('SET', claveJugador, partidaId)
            if ttlPartida and ttlPartida > 0 then
                redis.call('EXPIRE', claveJugador, ttlPartida)
            end
        end
    end
end

redis.call('SET', clavePartida, jsonPartida)
return 1