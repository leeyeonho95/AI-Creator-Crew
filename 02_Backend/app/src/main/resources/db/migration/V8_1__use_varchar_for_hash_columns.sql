-- 해시 컬럼을 char(64)에서 varchar(64)로 바꾼다.
--
-- char(n)은 blank-padded 타입이다. 값이 짧으면 공백을 채워 저장하고 비교할 때도 공백을 무시하므로,
-- 실수로 63자를 넣어도 조용히 통과하고 조회 결과에 공백이 붙어 나올 수 있다. Hibernate가 String
-- 필드를 varchar로 매핑하는 것과도 맞지 않아, 엔티티마다 @JdbcTypeCode(SqlTypes.CHAR)를 붙여
-- ddl-auto=validate를 통과시켜야 했다. 그 애너테이션을 빠뜨리면 기동이 실패한다.
--
-- 길이와 형식은 이미 CHECK 제약이 강제한다.
--   votes.ck_votes_pair_token_hash_format         pair_token_hash ~ '^[0-9a-f]{64}$'
--   blockchain_requests.ck_..._payload_hash       payload_hash ~ '^[0-9a-f]{64}$'
-- 따라서 고정 길이 타입으로 얻는 것이 없고, blank-padding의 함정만 남는다.
--
-- 운영 DB에는 같은 ALTER를 손으로 적용해 이미 varchar(64)다. 같은 타입으로 다시 바꾸는 것은
-- 무해하므로 이 마이그레이션은 어느 환경에서 돌아도 같은 상태로 수렴한다.
-- unique 인덱스와 CHECK 제약은 타입 변경 시 그대로 유지된다.

ALTER TABLE blockchain_requests ALTER COLUMN payload_hash    TYPE varchar(64);
ALTER TABLE votes               ALTER COLUMN pair_token_hash TYPE varchar(64);
