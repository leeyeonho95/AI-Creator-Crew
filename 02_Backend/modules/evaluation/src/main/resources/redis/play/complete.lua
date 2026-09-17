-- 세션 완료. 미소비 Pair를 버리고 상태를 COMPLETED로 바꾼 뒤 TTL을 짧게 줄인다. 멱등이다.
-- KEYS[1] 세션 Hash, KEYS[2] 큐 List, KEYS[3] 노출 Set
-- ARGV[1] 완료 후 TTL(초), ARGV[2] Pair 키 접두어
-- 반환: 1 이번에 완료, 0 이미 완료였음, -2 세션 없음
-- Pair 키를 접두어로 조합하므로 단일 노드 전제다. 클러스터로 가면 큐의 Pair 삭제를 Java 쪽으로 옮긴다.

if redis.call('EXISTS', KEYS[1]) == 0 then
  return -2
end

local previous = redis.call('HGET', KEYS[1], 'status')
local queued = redis.call('LRANGE', KEYS[2], 0, -1)
for _, pairId in ipairs(queued) do
  redis.call('DEL', ARGV[2] .. pairId)
end
redis.call('DEL', KEYS[2])
redis.call('HSET', KEYS[1], 'status', 'COMPLETED')

local ttl = tonumber(ARGV[1])
redis.call('EXPIRE', KEYS[1], ttl)
redis.call('EXPIRE', KEYS[3], ttl)

if previous == 'ACTIVE' then
  return 1
end
return 0
