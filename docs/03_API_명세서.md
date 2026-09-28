# API 명세서

**아크크 (AICC)** · 2026-09-28 · 기준 배포본 `prod-192`

공개 API **100개** + 개발 전용 **6개** = 총 **106개**. 컨트롤러 코드에서 추출했다.

- 운영 base URL: `https://j15a302.p.ssafy.io/api`
- 개발 base URL: `https://j15a302.p.ssafy.io/dev/api`

---

## 1. 공통 규약

### 1-1. 요청 경로와 라우팅

사용자 요청은 **Gateway(nginx)** 가 받아 경로별로 서비스에 넘긴다.
프론트엔드는 어느 서비스가 받는지 알 필요가 없다.

```
브라우저 → 호스트 nginx(:443) → /api/ → Gateway → 각 서비스
```

### 1-2. 인증

| 항목 | 내용 |
| --- | --- |
| 방식 | JWT (HttpOnly 쿠키) |
| 발급 | `identity-service` 만 |
| 검증 | 모든 서비스 (`JWT_SECRET_BASE64` 공유) |
| 갱신 | `POST /api/auth/refresh` |

인증이 필요한 endpoint 에 토큰이 없으면 **401 `UNAUTHENTICATED`** 를 반환한다.

### 1-3. 응답 형식

성공:

```json
{ "data": { } }
```

실패:

```json
{ "code": "INSUFFICIENT_TOKEN", "message": "토큰이 모자랍니다", "detail": { } }
```

**서버 `message` 를 화면에 그대로 뿌리지 않는다.** 프론트가 아는 `code` 만 문장으로 옮기고
나머지는 일반 문구로 덮는다. 프록시가 죽으면 「Bad Gateway」가 화면에 올라오기 때문이다.

### 1-4. 주요 에러 코드

| 코드 | 상황 |
| --- | --- |
| `UNAUTHENTICATED` | 로그인 필요 |
| `UNAUTHORIZED` | 권한 없음 |
| `VALIDATION_ERROR` | 입력값 오류 |
| `INSUFFICIENT_TOKEN` | 토큰 부족 (`detail.required`, `detail.balance` 포함) |
| `DAILY_QUOTA_EXCEEDED` | 일일 한도 초과 |
| `EXTERNAL_SERVICE_UNAVAILABLE` | AI 서버 등 외부 장애 |
| `BAD_REQUEST` | 잘못된 요청 (AI 서버 반려 포함) |

### 1-5. 내부 API (`/internal/v1/**`)

서비스 사이 호출 전용이다. **외부에서 접근할 수 없다** — Gateway 와 호스트 nginx 양쪽에서 차단한다.
`X-Internal-Api-Key` 헤더를 각 컨트롤러가 검사한다.

이 문서는 공개 API 만 다룬다. 내부 API 는 [04_시스템_아키텍처.md](04_시스템_아키텍처.md) 참조.

---

## 2. 경로별 담당 서비스

Gateway 가 경로 접두사로 분배한다. 정본은 `02_Backend/infra/nginx/msa.conf` 다.

| 경로 | 담당 서비스 | 포트 |
| --- | --- | --- |
| `/api/auth/**` · `/api/users/me` | identity-service | 8081 |
| `/api/works/**` · `/api/styles` · `/api/tags/**` | artwork-service | 8082 |
| `/api/admin/works/**` · `/api/admin/ai/**` | artwork-service | 8082 |
| `/api/play/**` · `/api/rankings/**` · `/api/seasons/**` · `/api/game/**` | evaluation-service | 8083 |
| `/api/works/{id}/rating` · `/api/admin/rewards/**` | evaluation-service | 8083 |
| `/api/studio/**` · `/api/coach/**` · `/api/tokens/balance` | studio-service | 8085 |
| `/api/mentors/**` · `/api/mentorings/**` · `/api/admin/mentorings/**` | mentoring-service | 8086 |
| 그 밖의 모든 `/api/**` | backend (app) | 8080 |

### 경로가 겹쳐 갈라지는 곳 — **주의**

| 경로 | 담당 | 비고 |
| --- | --- | --- |
| `GET /api/users/me/wallet` | backend | **메서드로 갈린다** |
| `PATCH /api/users/me/wallet` | identity-service | |
| `/api/studio/works/{id}/classification` · `submit` | **artwork-service** | 나머지 `/api/studio/**` 는 studio |
| `/api/users/me/works/{id}/report` | **backend** | 나머지 `/api/users/me/works/**` 는 artwork |

라우팅을 고칠 때 가장 밟기 쉬운 지뢰다.

---

## 3. 인증 · 사용자 (identity-service · 16개)

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/auth/ssafy/login` | SSAFY 인가 화면으로 리다이렉트 | — |
| GET | `/api/auth/ssafy/callback` | 인가 코드 교환 → JWT 발급 | — |
| GET | `/api/auth/google/login` | Google 인가 화면 | — |
| GET | `/api/auth/google/callback` | 인가 코드 교환 | — |
| GET | `/api/auth/kakao/login` | Kakao 인가 화면 | — |
| GET | `/api/auth/kakao/callback` | 인가 코드 교환 | — |
| POST | `/api/auth/signup` | 로컬 회원가입 | — |
| POST | `/api/auth/login` | 로컬 로그인 | — |
| POST | `/api/auth/local/login` | 로컬 로그인 (구 경로) | — |
| GET | `/api/auth/check-id` | 아이디 중복 확인 | — |
| GET | `/api/auth/check-nickname` | 닉네임 중복 확인 | — |
| POST | `/api/auth/refresh` | 토큰 갱신 | 쿠키 |
| POST | `/api/auth/logout` | 로그아웃 | ✓ |
| GET | `/api/users/me` | 내 정보 | ✓ |
| PATCH | `/api/users/me` | 내 정보 수정 | ✓ |
| PATCH | `/api/users/me/wallet` | **지갑 주소 연결** | ✓ |

> 운영에서 `/api/auth/local/` 은 호스트 nginx 가 **404 로 막는다.** 소셜 인증만 쓴다.

---

## 4. 작품 (artwork-service · 21개)

### 4-1. 업로드

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| POST | `/api/works` | 작품 레코드 생성 (메타데이터) | ✓ |
| POST | `/api/works/{workId}/upload-url` | **presigned URL 발급** | ✓ |
| POST | `/api/works/{workId}/upload-complete` | 업로드 완료 통지 → 분석 큐잉 | ✓ |

브라우저가 presigned URL 로 **MinIO 에 직접** 올린다. 백엔드가 이미지 바이트를 받지 않는다.

### 4-2. 조회

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/works` | 갤러리 목록 (무한 스크롤·필터·정렬) | — |
| GET | `/api/works/{workId}` | 작품 상세 | — |
| GET | `/api/works/{workId}/download` | 원본 내려받기 | ✓ |
| GET | `/api/works/{workId}/provenance` | **온체인 등록 증명** (tx 해시·블록) | — |
| GET | `/api/styles` | 스타일 8종 목록 | — |
| GET | `/api/tags/suggest` | 태그 자동완성·연관 태그 | — |

### 4-3. 분석

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/works/{workId}/analysis` | AI 분석 결과 (태그·스타일·유해성) | ✓ |
| POST | `/api/works/{workId}/analysis/retry` | 분석 재시도 | ✓ |

### 4-4. 내 작품

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/users/me/works` | 내 작품 목록 (출품·보관함) | ✓ |
| PATCH | `/api/users/me/works/{workId}` | 제목·태그·프롬프트 공개 설정 수정 | ✓ |
| POST | `/api/users/me/works/{workId}/hidden` | 숨김 전환 | ✓ |

### 4-5. 스튜디오 생성물 출품

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| POST | `/api/studio/classify` | 생성물 즉시 분류 | ✓ |
| GET | `/api/studio/works/{workId}/classification` | 분류 결과 조회 | ✓ |
| POST | `/api/studio/works/{workId}/submit` | **출품 확정** | ✓ |

### 4-6. 프롬프트 열람권

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| POST | `/api/works/{workId}/prompt-unlock` | 열람권 구매 확정 (온체인 결제 후) | ✓ |

### 4-7. 관리자

| 메서드 | 경로 | 설명 | 권한 |
| --- | --- | --- | --- |
| GET | `/api/admin/works` | 검수 대기 목록 | ADMIN |
| POST | `/api/admin/works/{workId}/decide` | 승인 · 반려 | ADMIN |
| POST | `/api/admin/ai/vocabulary/sync` | AI 어휘 동기화 | ADMIN |

---

## 5. 투표 · 레이팅 · 게임 (evaluation-service · 20개)

### 5-1. 투표

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/play/availability` | 스타일별 참여 가능 여부·작품 수 | ✓ |
| GET | `/api/play/today` | 오늘 참여 현황·남은 한도 | ✓ |
| GET | `/api/play/demo` | 비로그인 체험 | — |
| POST | `/api/play/start` | 세션 시작 (스타일·방식·횟수) | ✓ |
| GET | `/api/play/{sessionId}/next` | **다음 쌍** — 창작자 정보 없음 | ✓ |
| POST | `/api/play/{sessionId}/pick` | 선택 제출 | ✓ |
| POST | `/api/play/{sessionId}/finish` | 세션 종료 → 보상 지급 | ✓ |

**`/next` 응답에 창작자·레이팅·티어가 없다.** 프론트가 안 그리는 게 아니라 담기지 않는다.

### 5-2. 레이팅·랭킹

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/works/{workId}/rating` | 작품 레이팅·경기 수·티어 | — |
| GET | `/api/rankings/works` | 누적 작품 랭킹 | — |
| GET | `/api/rankings/creators` | 누적 창작자 랭킹 | — |
| GET | `/api/rankings/monthly/works` | **월별** 작품 랭킹 | — |
| GET | `/api/rankings/monthly/creators` | **월별** 창작자 랭킹 | — |
| GET | `/api/rankings/me` | 내 순위와 변화량 | ✓ |
| GET | `/api/seasons/matches` | **시즌 경기 로그** (검증용 공개 데이터) | — |

### 5-3. 게임

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| POST | `/api/game/{kind}/start` | 게임 시작 (`rating` · `prompt`) | ✓ |
| GET | `/api/game/{kind}/{gameId}/quiz` | 문제 조회 | ✓ |
| POST | `/api/game/{kind}/{gameId}/answer` | 답 제출 → 정답·보상 | ✓ |

### 5-4. 관리자

| 메서드 | 경로 | 설명 | 권한 |
| --- | --- | --- | --- |
| GET | `/api/admin/rewards` | 보상 지급 현황 | ADMIN |
| GET | `/api/admin/rewards/failed` | 실패한 지급 | ADMIN |
| POST | `/api/admin/rewards/{kind}/{claimId}/retry` | 재전송 | ADMIN |

---

## 6. 스튜디오 · 코칭 · 토큰 (studio-service · 13개)

### 6-1. 생성

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/studio/models` | **모델 목록** (활성만, sortOrder 순) | ✓ |
| POST | `/api/studio/generate` | 생성 시작 → 홀드 + 큐 발행 | ✓ |
| GET | `/api/studio/jobs/{jobId}` | 진행 상태 폴링 (2초 간격, 120초 상한) | ✓ |
| POST | `/api/studio/jobs/{jobId}/settle` | **소각 확정** (tx 해시 전달) | ✓ |
| GET | `/api/studio/creations` | 내 생성물 목록 | ✓ |

**`/api/studio/models` 응답 필드 (8개 고정)**

```json
{ "id": "sdxl-base", "name": "SDXL 1.0", "priceToken": 30, "sortOrder": 20,
  "isActive": true, "aspects": ["1:1","4:5","3:2","16:9","9:16"],
  "resolutions": [1024, 1536], "canEdit": false }
```

체크포인트 경로·스텝 범위 같은 엔진 세부는 **나가지 않는다.** AI 서버가 들고 있다.

### 6-2. AI 프롬프트 코칭

한국어 의도를 영어 프롬프트로 조립하는 대화형 도구다. 전부 큐를 거쳐 GPU 로 간다.

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| POST | `/api/coach/parse` | 한국어 문장 해석 |
| POST | `/api/coach/classify` | 의도 분류 |
| POST | `/api/coach/subject-count` | 주제 개수 판정 |
| POST | `/api/coach/subject-ask` | 주제 되묻기 |
| POST | `/api/coach/compose` | 문장 구성 |
| POST | `/api/coach/assemble` | **최종 프롬프트 조립** |
| GET | `/api/coach/taxonomy` | 분류 체계 조회 |

### 6-3. 토큰

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/tokens/balance` | 잔액·홀드·사용 가능액 | ✓ |

`balance` 는 **체인 값**이고 `held` 는 DB 의 홀드다. `available = balance - held`.
`balance: null` 은 「모른다」다 — 지갑 미연결이거나 조회 실패다. 0으로 치면 안 된다.

---

## 7. 멘토링 (mentoring-service · 12개)

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/mentors` | 멘토 목록 (스타일 필터·정렬) | ✓ |
| GET | `/api/mentors/{userId}` | 멘토 프로필·자격 근거 | ✓ |
| POST | `/api/mentorings` | **요청 생성** (온체인 예치 후) | ✓ |
| GET | `/api/mentorings/mine` | 내가 보낸 요청 | ✓ |
| GET | `/api/mentorings/inbox` | 받은 요청함 | ✓ |
| GET | `/api/mentorings/{threadId}` | 스레드 상세 | ✓ |
| POST | `/api/mentorings/{threadId}/respond` | 수락 · 거절 | ✓ |
| POST | `/api/mentorings/{threadId}/answer` | 답변 등록 → 지급 트리거 | ✓ |
| POST | `/api/mentorings/{threadId}/rate` | 답변 평가 | ✓ |
| POST | `/api/mentorings/{threadId}/archive` | 보관 | ✓ |
| GET | `/api/admin/mentorings/chain-failures` | 체인 실패 목록 | ADMIN |
| POST | `/api/admin/mentorings/{threadId}/chain-failures/reprocess` | 재처리 | ADMIN |

---

## 8. 프로필 · 리포트 · 관리자 (backend · 18개)

`backend` 는 **화면 조립**만 한다. 여러 서비스의 내부 API 를 불러 한 응답으로 합친다.

### 8-1. 내 정보

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/users/me/profile` | 내 프로필 (성적·대표작 포함) | ✓ |
| GET | `/api/users/me/settings` | 설정 조회 | ✓ |
| PATCH | `/api/users/me/settings` | 설정 변경 (공개 범위 등) | ✓ |
| GET | `/api/users/me/wallet` | **토큰 내역** (획득·사용) | ✓ |
| POST | `/api/users/me/profile-image` | 프로필 사진 업로드 | ✓ |
| DELETE | `/api/users/me/profile-image` | 프로필 사진 삭제 | ✓ |
| GET | `/api/users/{userId}` | 공개 프로필 | — |

`/api/me/profile` · `/api/me/settings` · `/api/me/wallet` 은 같은 기능의 **별칭 경로**다.

### 8-2. 리포트

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/users/me/works/{workId}/report` | **패배 분석 리포트** | ✓ |

레이팅 추이·접전 패배·약점/강점 유형·천적·상대 분포·나를 이긴 작품을 한 번에 돌려준다.
evaluation-service 와 artwork-service 양쪽을 불러 조립한다.

### 8-3. 관리자

| 메서드 | 경로 | 설명 | 권한 |
| --- | --- | --- | --- |
| GET | `/api/admin/dashboard` | **통합 대시보드** (6개 서비스 집계) | ADMIN |
| GET | `/api/admin/users` | 유저 검색 | ADMIN |
| POST | `/api/admin/users/{handle}/sanction` | 제재 | ADMIN |
| GET | `/api/admin/styles` | 스타일 목록 | ADMIN |
| POST | `/api/admin/styles/{styleId}/active` | 활성 · 비활성 | ADMIN |

### 8-4. 시스템

| 메서드 | 경로 | 설명 | 인증 |
| --- | --- | --- | --- |
| GET | `/api/system/status` | 서비스 상태 | — |

---

## 9. 헬스체크

Gateway 가 서비스별 준비 상태를 중계한다. 배포 검증(`health-check.sh`)이 쓴다.

| 경로 | 대상 |
| --- | --- |
| `/actuator/health` | Gateway 자신 |
| `/actuator/health/ready/identity` | identity-service |
| `/actuator/health/ready/artwork` | artwork-service |
| `/actuator/health/ready/evaluation` | evaluation-service |
| `/actuator/health/ready/studio` | studio-service |
| `/actuator/health/ready/mentoring` | mentoring-service |
| `/actuator/health/ready/legacy-app` | backend (app) |

**`blockchain-service` 는 Gateway 에 경로가 없다.** 내부 전용이라 사용자 요청이 닿지 않는다.

업스트림이 응답하지 않으면 Gateway 가 **503** 과 함께 `{"status":"DOWN","reason":"upstream unreachable"}`
을 돌려준다. 서비스가 뜨는 중일 때 나온다.

---

## 10. 개발 전용 (운영에 없음)

`@Profile("local")` 이라 배포 스택(`prod` 프로파일)에는 **핸들러가 아예 없다.**

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| GET | `/dev/studio/ping` | GPU 큐 왕복 확인 |
| GET | `/dev/studio/models-diff` | **AI 레지스트리 ↔ DB 시드 대조** |
| GET | `/dev/auth-test` | 인증 테스트 페이지 |
| GET | `/dev/play-test` | 투표 테스트 페이지 |
| GET | `/dev/blockchain-test` | 체인 테스트 페이지 |
| GET | `/dev/assets/test-ui.css` | 위 테스트 페이지들의 스타일 |

`models-diff` 는 모델 표가 두 곳(AI 레지스트리·DB)에 있어서 만든 도구다.
한쪽만 고치면 화면 단가와 실제 과금이 갈리는데, 그걸 사람 눈 말고 알아챌 방법이 없다.

---

## 관련 문서

| 문서 | 내용 |
| --- | --- |
| [04_시스템_아키텍처.md](04_시스템_아키텍처.md) | 서비스 구성·내부 API·통신 |
| [02_기능_명세서.md](02_기능_명세서.md) | 각 API 가 구현하는 기능 |
| [05_데이터베이스_설계.md](05_데이터베이스_설계.md) | 응답에 담기는 데이터의 출처 |
| [07_AI_파이프라인.md](07_AI_파이프라인.md) | 생성·분석·코칭의 비동기 경로 |
