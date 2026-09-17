-- 해시 컬럼을 char(64) 에서 varchar(64) 로 바꾼다.
--
-- 엔티티는 String + @Column(length = 64) 로 선언돼 있고, Hibernate 는 이를
-- varchar(64) 로 해석한다. DB 는 bpchar(CHAR) 라 ddl-auto: validate 가 거부했다.
--
--   Schema validation: wrong column type encountered in column [payload_hash]
--   in table [blockchain_requests]; found [bpchar (Types#CHAR)]
--
-- 이 검증은 테스트만이 아니라 컨테이너가 뜰 때도 돈다. 고치지 않으면
-- 배포된 백엔드도 EntityManagerFactory 생성 단계에서 죽는다.
--
-- 반대 방향(엔티티에 columnDefinition = "char(64)")을 택하지 않은 이유:
-- char(n) 은 blank-padded 라 JPA 로 읽을 때 공백이 따라붙어 비교가 어긋난다.
-- 길이는 아래 CHECK 제약이 이미 강제하고 있으므로 varchar 로 충분하다.
--
-- 값이 정확히 64자라 패딩이 없다. 타입 변환으로 데이터가 바뀌지 않는다.
-- CHECK 제약과 UNIQUE 인덱스는 타입 변경 후에도 그대로 유효하다.

ALTER TABLE blockchain_requests
    ALTER COLUMN payload_hash TYPE varchar(64);

ALTER TABLE votes
    ALTER COLUMN pair_token_hash TYPE varchar(64);
