# 04_Test — API 적재 점검 페이지

배포된 백엔드 API를 브라우저에서 눌러보고, **DB에 실제로 남았는지**까지 확인하는 도구다.

<https://j15a302.p.ssafy.io/dev/test/>

**dev 스택에만 배포된다.** `06_Infra/scripts/lib.sh` 의 `DEV_ONLY_SERVICES` 가 막는다.
실제 API를 호출해 행을 만드는 도구라 운영에 두면 누구든 열어서 운영 데이터를 만들 수 있다.

---

## 하는 일

| | 호출 | 확인 대상 |
| --- | --- | --- |
| 1. 연결 | `GET /api/system/status` · `/styles` · `/works` · `/rankings/works` | 백엔드 응답, `tags`·`artworks` |
| 2. 로그인 | OAuth 이동 → `GET /api/users/me` | JWT 쿠키 |
| 3. 사용자 쓰기 | `PATCH /api/users/me` · `/me/wallet` | `users` |
| 4. 작품 업로드 | `POST /api/works` → presigned PUT → `upload-complete` | `artworks` + MinIO |
| 5. 투표 | `POST /api/play/start` → `next` → `pick` | `play_sessions` · `votes` |

핵심은 **쓰기 뒤에 반드시 다시 읽는다**는 점이다. 쓰기 응답이 200이어도 그건
"요청을 받았다"는 뜻이지 "남았다"는 뜻이 아니다. 3·4·5번은 쓰기 직후 조회 API를
한 번 더 호출해 값을 대조하고, 그 결과를 초록/빨강으로 보여준다.

---

## 알아둘 것

### 로컬 전용 로그인은 배포에 없다

`02_Backend` 에 `/api/auth/local/login` 과 `/dev/auth-test` 같은 편의 도구가 있지만
전부 `@Profile("local")` 이다. 배포 스택은 `SPRING_PROFILES_ACTIVE=prod` 로 뜨므로
**실제 OAuth(SSAFY·Google·Kakao)로만 로그인할 수 있다.**

### CSRF 쿠키 이름이 환경마다 다르다

`docker-compose.dev.yml` 이 dev 에서만 이름과 범위를 바꾼다.

```yaml
CSRF_COOKIE_NAME: AICC_DEV_XSRF_TOKEN
CSRF_COOKIE_PATH: /dev
```

페이지가 세 후보를 순서대로 찾아 쓴다. **쿠키 범위가 `/dev` 라서 이 페이지가
`/dev/test/` 아래에 있어야 한다.** 다른 경로로 옮기면 상태 변경 요청이 403 이 된다.

### API 주소를 경로에서 유도한다

```js
const BASE = location.pathname.replace(/\/test\/?$/, '');   // "/dev"
const API  = BASE + '/api';
```

빌드 인자도 환경변수도 없다. 같은 파일이 어디에 올라가든 동작한다.

### 의존성이 없다

빌드 도구도 패키지도 쓰지 않는다. 의도적이다. **배포가 제대로 됐는지 확인하는
도구가 그 자신의 번들러 때문에 깨지면 쓸모가 없다.** 파일 하나, 의존성 0개로 유지한다.

---

## 실패했을 때 읽는 법

| 증상 | 원인 |
| --- | --- |
| 1번이 502 | 백엔드 컨테이너가 죽었다. `docker compose ps` |
| 상태 변경이 403 | CSRF 쿠키가 없다. GET 을 한 번 부르면 발급된다 |
| 3·4·5번이 401 | 비로그인. 2번에서 OAuth 로 로그인 |
| 4번 2단계에서 네트워크 실패 | `MINIO_PUBLIC_ENDPOINT` 가 `http://minio:9000` 이다. 브라우저가 닿는 주소여야 한다 |
| 4번 2단계가 403 | presigned 서명 불일치. nginx 가 경로나 Host 를 고쳐 쓰고 있다 |
| 4번 3단계가 실패 | 버킷이 없거나 이미지 조건(PNG/JPEG/WebP · 10MB 이하 · 짧은 변 1024px 이상) 미달 |
| 5번 "작품이 N개 더 필요" | 스타일당 8개 이상이어야 세션이 열린다. 4번으로 채운다 |

「샘플 생성」 버튼은 1024×1024 PNG 를 캔버스로 즉석에서 만든다. 이미지 파일을
따로 준비하지 않아도 업로드 경로 전체를 확인할 수 있다.

---

## DB 에서 직접 확인

페이지가 보여주는 값과 DB 가 같은지 교차 확인할 때 쓴다.
접속 방법은 `06_Infra/README.md` 참고.

```sql
SELECT id, nickname, wallet_address FROM users ORDER BY id DESC LIMIT 5;
SELECT id, title, status, created_at FROM artworks ORDER BY id DESC LIMIT 5;
SELECT id, play_session_id, selected_artwork_id, voted_at FROM votes ORDER BY id DESC LIMIT 5;
```

**스키마를 손으로 고치지 않는다.** `CREATE TABLE` 이나 `ALTER TABLE` 을 직접 실행하면
`flyway_schema_history` 와 어긋나 그 DB 의 이후 마이그레이션이 전부 막힌다.
변경은 `02_Backend/app/src/main/resources/db/migration/` 에 번호를 붙인 새 파일로만 한다.
