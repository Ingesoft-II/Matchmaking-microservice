local clavePartida = KEYS[1]
local partidaId = ARGV[1]
local ttl = tonumber(ARGV[2])

for i = 2, #KEYS do
    redis.call('DEL', KEYS[i])
end

redis.call('SET', clavePartida .. ':terminada', '1')
if ttl and ttl > 0 then
    redis.call('EXPIRE', clavePartida .. ':terminada', ttl)
end

return 1