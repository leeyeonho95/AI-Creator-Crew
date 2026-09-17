-- Pair 발급. 세션 상태·목표 수·큐 상한 안에서 앞에서부터 가능한 만큼 발급한다.
-- KEYS[1] 세션 Hash, KEYS[2] 큐 List, KEYS[3] 노출 Set, KEYS[4..] 발급할 Pair Hash 키(순서대로)
-- ARGV[1] 세션 TTL(초), ARGV[2] 큐 상한, ARGV[3] 발급 시각(epoch ms), ARGV[4] sessionId,
-- ARGV[5..] Pair마다 6개: pairId, a, b, gold(0/1), band, position
-- 반환: 발급 수(0 이상). -2 세션 없음, -3 완료된 세션, -4 목표 도달

if redis.call('EXISTS', KEYS[1]) == 0 then
  return -2
end
if redis.call('HGET', KEYS[1], 'status') ~= 'ACTIVE' then
  return -3
end

local requested = #KEYS - 3
local allowed = requested

local queued = redis.call('LLEN', KEYS[2])

-- 목표 제한은 donePairs + 큐 길이 기준이다(api.md 2.4 처리 3). issuedPairs는 줄지 않으므로
-- 그것으로 제한하면 보여 줄 수 없어 버린 Pair가 목표 몫을 영구히 먹는다 — 목표 10쌍 세션이 9쌍에서 끝난다.
-- issuedPairs는 추첨 위치(블록 템플릿) 계산용으로만 계속 누적한다.
local target = redis.call('HGET', KEYS[1], 'targetPairs')
if target and target ~= '' then
  local done = tonumber(redis.call('HGET', KEYS[1], 'donePairs') or '0')
  local remaining = tonumber(target) - done - queued
  if remaining <= 0 then
    return -4
  end
  if remaining < allowed then
    allowed = remaining
  end
end

local room = tonumber(ARGV[2]) - queued
if room <= 0 then
  return 0
end
if room < allowed then
  allowed = room
end

local ttl = tonumber(ARGV[1])
for i = 1, allowed do
  local base = 4 + (i - 1) * 6
  local pairKey = KEYS[3 + i]
  local pairId = ARGV[base + 1]
  redis.call('HSET', pairKey,
    'sid', ARGV[4],
    'a', ARGV[base + 2],
    'b', ARGV[base + 3],
    'gold', ARGV[base + 4],
    'band', ARGV[base + 5],
    'position', ARGV[base + 6],
    'issuedAt', ARGV[3])
  redis.call('EXPIRE', pairKey, ttl)
  redis.call('RPUSH', KEYS[2], pairId)
  redis.call('SADD', KEYS[3], ARGV[base + 2], ARGV[base + 3])
end

redis.call('HINCRBY', KEYS[1], 'issuedPairs', allowed)
redis.call('EXPIRE', KEYS[1], ttl)
redis.call('EXPIRE', KEYS[2], ttl)
redis.call('EXPIRE', KEYS[3], ttl)
return allowed
