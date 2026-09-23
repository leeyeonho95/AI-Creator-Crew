-- Pair 1회 소비. 세션이 살아 있고 Pair가 그 세션의 것일 때만 삭제하고 진행 수를 올린다.
-- KEYS[1] Pair Hash, KEYS[2] 세션 Hash, KEYS[3] 큐 List, KEYS[4] 노출 Set
-- ARGV[1] sessionId, ARGV[2] 세션 TTL(초), ARGV[3] pairId
-- 반환: 1 소비, 0 Pair 없음, -1 다른 세션의 Pair, -2 세션 없음, -3 완료된 세션

if redis.call('EXISTS', KEYS[2]) == 0 then
  return -2
end
if redis.call('HGET', KEYS[2], 'status') ~= 'ACTIVE' then
  return -3
end
if redis.call('EXISTS', KEYS[1]) == 0 then
  return 0
end
if redis.call('HGET', KEYS[1], 'sid') ~= ARGV[1] then
  return -1
end

redis.call('DEL', KEYS[1])
redis.call('LREM', KEYS[3], 0, ARGV[3])
redis.call('HINCRBY', KEYS[2], 'donePairs', 1)

local ttl = tonumber(ARGV[2])
redis.call('EXPIRE', KEYS[2], ttl)
redis.call('EXPIRE', KEYS[3], ttl)
redis.call('EXPIRE', KEYS[4], ttl)
return 1
