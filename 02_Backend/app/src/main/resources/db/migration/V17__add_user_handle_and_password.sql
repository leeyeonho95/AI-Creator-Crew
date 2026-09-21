-- 자체 가입(아이디·비밀번호)을 받기 위한 자리. 소셜 로그인 흐름은 건드리지 않는다.
--
-- handle 은 로그인 아이디이면서 공개 프로필 주소(`/u/:handle`)다. 지금까지는 컬럼이
-- 없어서 MyProfileService.handleOf() 가 `"u" + userId` 로 지어내고 있었다.
-- 백필에 같은 규칙을 쓰므로 이미 나간 프로필 주소가 그대로 유지된다.
--
-- password_hash 는 별도 테이블로 빼지 않고 auth_identities 에 둔다. 테이블을 나누면
-- auth_identities 가 없는 사용자가 생기는데, 기존 코드가 AuthIdentity 를 @OneToOne
-- (optional = false) 으로 전제하고 있어 그 순간 깨진다. OAuth 행은 null 이다.

ALTER TABLE users
    ADD COLUMN handle varchar(20);

-- 기존 행 백필. handleOf() 와 같은 규칙이라 주소가 안 바뀐다.
-- id 는 bigint 지만 19자리까지 갈 일이 없으므로 varchar(20) 안에 들어간다.
UPDATE users
   SET handle = 'u' || id
 WHERE handle IS NULL;

-- 대소문자를 무시한다.
--
-- nickname 이 이미 uk_users_nickname_normalized 로 같은 방식을 쓰고, 프론트
-- check-id 도 toLowerCase() 로 비교한다. 구분하게 두면 Admin 과 admin 이 따로
-- 만들어지는데 중복 확인은 한쪽만 막아서, 화면에서는 「쓸 수 있다」고 하고
-- 가입에서 unique 위반이 난다.
--
-- NULL 은 서로 중복으로 보지 않으므로 아직 handle 이 없는 행이 있어도 된다.
CREATE UNIQUE INDEX uk_users_handle
    ON users (lower(handle));

-- BCrypt 는 60자다. 알고리즘을 바꿔도 들어가도록 100 으로 둔다.
ALTER TABLE auth_identities
    ADD COLUMN password_hash varchar(100);
