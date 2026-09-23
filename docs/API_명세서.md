# AICC 통합 API 명세서

작성 기준일: 2026-09-21 · 대상 브랜치: `dev` (`124d6af`)

프로젝트 전체의 서비스 경계를 한 곳에 모은 문서다. **Backend(Spring Boot)** 와
**ML(FastAPI)** 를 다루고, **GPU 작업 큐(AMQP)** 계약을 §5에 둔다. Node listener 계약은
[Chain API 명세 v2](../03_Chain/docs/Chain_API_명세_v2.md) 를 참조로 연결만 한다.

경계가 HTTP 하나가 아니다. GPU 서버는 교육망 때문에 EC2가 먼저 부를 수 없어
**큐로만** 오간다(§5). 그것도 서비스 간 계약이므로 여기 적는다.

정본 관계는 다음과 같다. 이 문서와 어긋나면 **코드가 먼저이고, 그다음이 각 파트의 상세 문서**다.

| 범위 | 정본 문서 | 이 문서의 역할 |
| --- | --- | --- |
| Backend endpoint 상세 | [02_Backend/docs/api-specification.md](../02_Backend/docs/api-specification.md) | 목록과 상태 요약, 교차 검증 |
| Backend 호출 규칙 | [02_Backend/docs/frontend-api-contract.md](../02_Backend/docs/frontend-api-contract.md) | 공통 규칙 발췌 |
| ML endpoint | (없음 — **이 문서가 정본**) | 전체 요청·응답 명세 |
| Node listener | [03_Chain/docs/Chain_API_명세_v2.md](../03_Chain/docs/Chain_API_명세_v2.md) | 호출 주체와 경로만 정리 |

---

## 1. 서비스 경계

```text
브라우저 ──(80/443)── nginx ──/api/──> Spring Boot :8080 ──┬──> PostgreSQL / Redis / MinIO
                                                          ├──> ML (FastAPI) :8000   /analyze · /vocabulary
                                                          ├──> chain-listener :3000 /ops/*
                                                          └──> RabbitMQ :5672  gpu_queue ──┐
                                      chain-listener ──> Spring /internal/chain/confirmed  [미구현]
                                                                                           │
  GPU 서버 (교육망) ── SSH 역터널 ──> RabbitMQ  gpu_queue 소비 / gpu_result_queue 발행 <──┘
                           └──> GPU 워커 ──> AI 서버(FastAPI) :8000 ──> MinIO
```

- 외부에 열린 포트는 22 / 80 / 443뿐이다. ML·listener·RabbitMQ는 컨테이너 네트워크 전용이다.
- nginx에 `/chain` location은 없다. 브라우저는 listener에 도달할 수 없다.
- **FE는 ML을 직접 부르지 않는다.** 반드시 Spring을 거친다.
- **EC2 → GPU 방향은 막혀 있다.** GPU 서버가 SSH 역터널로 EC2의 브로커에 붙어
  큐에서 꺼내 간다. 그래서 GPU 쪽에는 부를 수 있는 HTTP 경로가 없다(§5).
- `ml` 컨테이너(CPU)와 GPU 서버의 AI 서버는 **같은 FastAPI 코드**다. 배포 스택에는
  `ml`이 뜨지 않고(`CHECK_SERVICES`) 실제 추론은 GPU 서버가 한다.

| 서비스 | 내부 주소 | 외부 prefix | 인증 |
| --- | --- | --- | --- |
| Backend | `http://backend:8080` | `/api` | JWT HttpOnly Cookie + CSRF |
| ML | `http://ml:8000` | 없음 | `X-Internal-Key` header |
| chain-listener | `http://chain-listener:3000` | 없음 | `X-Internal-Api-Key` header |
| RabbitMQ | `amqp://rabbitmq:5672` | 없음 | 계정 분리. 워커는 `gpuworker`(`^gpu_` 범위) |
| GPU 워커 · AI 서버 | 호출 불가 (역방향) | 없음 | 큐 메시지가 유일한 경계 (§5) |

---

## 2. Backend 공통 규칙

### 2.1 성공 응답

```json
{ "data": {} }
```

Cursor 목록:

```json
{ "data": { "items": [], "nextCursor": null, "hasNext": false, "total": 0 } }
```

예외는 `204 No Content`, OAuth redirect, 다운로드 redirect, Presigned URL, Actuator 표준 응답이다.

### 2.2 오류 응답

envelope로 감싸지 않는다.

```json
{
  "code": "VALIDATION_FAILED",
  "message": "요청 값이 올바르지 않습니다.",
  "traceId": "23571fb8-6b2f-4ecb-9fd0-676cf2344347",
  "fields": [],
  "details": null
}
```

| HTTP | code |
|---:|---|
| 400 | `INVALID_REQUEST`, `VALIDATION_FAILED` |
| 401 | `UNAUTHENTICATED` |
| 403 | `FORBIDDEN` |
| 404 | `RESOURCE_NOT_FOUND` |
| 405 | `METHOD_NOT_ALLOWED` |
| 409 | `CONFLICT` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` |
| 429 | `RATE_LIMITED` |
| 500 | `INTERNAL_SERVER_ERROR` |
| 503 | `EXTERNAL_SERVICE_UNAVAILABLE` |

도메인 오류 코드 전체 목록은 [api-specification.md §1.3](../02_Backend/docs/api-specification.md)에 있다.

> FE는 서버 코드를 화면 코드로 옮겨 적는다(`01_Frontend/src/shared/api/client.ts`의 `CODE_MAP`).
> 서버가 코드를 추가하면 그 표에도 한 줄을 넣어야 조건문이 조용히 죽지 않는다.

### 2.3 인증

- Access Cookie `AICC_ACCESS_TOKEN` (Path `/`, 15분), Refresh Cookie `AICC_REFRESH_TOKEN` (Path `/api/auth`, 1일 / 유지 시 14일).
- 모든 요청은 `credentials: 'include'`. JS는 JWT를 읽거나 저장하지 않는다.
- 상태 변경 요청은 `AICC_XSRF_TOKEN` Cookie 값을 `X-XSRF-TOKEN` header로 보낸다.
- 로그인 상태 판정 기준은 `GET /api/users/me`다.
- `/internal/**` 은 외부 SecurityFilterChain에서 전부 거부한다.

---

## 3. Backend API 목록

상태 표기: **구현** 호출 가능 · **로컬** `local` profile 전용 · **예정** Controller 없음.

### 3.1 시스템 · 운영

| 상태 | Method | Path | 인증 | 설명 |
| --- | --- | --- | --- | --- |
| 구현 | GET | `/api/system/status` | 공개 | Controller→Service→Repository→DB smoke |
| 구현 | GET | `/actuator/health` | 공개 | 운영 상태 정본 |
| 구현 | GET | `/v3/api-docs/external-api` | 공개 | 외부 OpenAPI JSON |
| 구현 | GET | `/v3/api-docs/internal-api` | 공개 | 내부 OpenAPI JSON |
| 구현 | GET | `/swagger-ui.html` | 공개 | Swagger UI |
| 구현 | GET | `/api/admin/works` | ADMIN | 검수 대기열. `tab=pending\|appeal\|done` → `{items, counts}` |
| 구현 | POST | `/api/admin/works/{workId}/decide` | ADMIN + CSRF | `{approved, reason, note}` 승인·반려. **승인이 AI 태그를 함께 적용한다** |
| 구현 | POST | `/api/admin/ai/vocabulary/sync` | ADMIN + CSRF | ML `/vocabulary`를 읽어 `tags` 갱신. `AI_ANALYSIS_ENABLED=true`일 때만 등록 |

### 3.2 인증 · 사용자

| 상태 | Method | Path | 인증 | 설명 |
| --- | --- | --- | --- | --- |
| 구현 | GET | `/api/auth/check-nickname?value=` | 공개 | `{available, reason}` |
| 구현 | POST | `/api/auth/refresh` | Refresh Cookie + CSRF | 토큰 회전, `{accessExpiresAt}` |
| 구현 | POST | `/api/auth/logout` | CSRF | `204`. 멱등 |
| 구현 | GET | `/api/auth/ssafy/login` · `/callback` | 공개 | `302` OAuth 시작 / 종료 |
| 구현 | GET | `/api/auth/google/login` · `/callback` | 공개 | 〃 |
| 구현 | GET | `/api/auth/kakao/login` · `/callback` | 공개 | 〃 |
| 로컬 | POST | `/api/auth/local/login` | 개발 key + CSRF | `LOCAL_AUTH_KEY` 필요 |
| 구현 | GET | `/api/users/me` | USER | `{id, nickname, role, status, walletAddress}` |
| 구현 | GET | `/api/users/me/profile` | USER | 내 프로필. 성적·활동·최근 작품·잔액을 한 번에 |
| 구현 | GET·PATCH | `/api/users/me/settings` | USER (+CSRF) | 내 정보. **보낸 칸만** 바꾼다 |
| 구현 | GET | `/api/users/me/wallet` | USER | 토큰 내역. `reason`·`page`·`size` |
| 구현 | GET | `/api/me/profile` · `/me/settings` · `/me/wallet` | USER | **전환기 별칭.** 프론트가 옮기면 지운다 |
| 구현 | PATCH | `/api/users/me` | USER + CSRF | 닉네임 2~12자 수정 |
| 구현 | PATCH | `/api/users/me/wallet` | USER + CSRF | 최초 1회 지갑 연결, `204` |
| 구현 | POST | `/api/auth/signup` · `/api/auth/login` | 공개 + CSRF | 아이디·비밀번호 가입·로그인(`LocalAccountController`) |
| 구현 | GET | `/api/auth/check-id?value=` | 공개 | 〃 |

OAuth 성공/실패 redirect query는 `?result=success&provider=` / `?result=failure&provider=&reason=`이며
code·provider token·AICC JWT를 절대 싣지 않는다.

`GET /api/users/me/profile` 의 `handle` 은 `users` 에 컬럼이 없어 **`u{userId}` 로 파생**한다.
명세의 `handle`(§3.2 `/api/auth/signup` 본문)은 자체 가입의 로그인 아이디이고 그 흐름이 미확정이다.
`profileImage` 는 컬럼이 없어 항상 `null`, `activity.mentorings` 는 테이블이 없어 항상 `0` 이다.
`standings` 는 **창작자 랭킹과 같은 규칙**(20경기 이상 상위 3작 평균, RTG-05)이라 자격 없는
스타일은 빠진다. `tokenBalance` 는 온체인 조회가 실패해도 **0 으로 내보내고 화면은 뜬다** —
`/api/users/me` 에 얹지 않는 이유가 이것이다(세션 판정 경로에 체인을 물리면 안 된다).

`GET /api/users/me/wallet` 은 **원장 표를 쓰지 않는다.** 이미 기록하고 있는 것에서 조립한다 —
가입 보상(`blockchain_requests` 확정분, 40) · 투표 보상(`play_sessions`, 쌍 × 2) ·
생성 소비(`studio_generate_jobs`, `hold_amount`). `wallet-address-design.md` 의
「오프체인 잔액 표를 두지 않는다」를 지키는 방법이고, **`balance` 는 계속 온체인 `balanceOf`** 다.
행의 `balanceAfter` 는 우리가 기록한 것의 누계라 지갑에서 직접 전송하면 체인과 갈린다 —
그래서 필터를 걸거나 두 번째 쪽부터는 누계를 내지 않는다(0).

`PATCH /api/users/me/wallet`은 커밋 후 주소당 1회 가입 보상 40 CREW Request를 만들어
listener에 제출한다. 보상 실패는 지갑 연결을 롤백하지 않는다.
충돌 코드는 `WALLET_MISMATCH`(같은 계정에 다른 주소), `WALLET_ALREADY_LINKED`(다른 계정이 사용 중)다.

### 3.3 작품

| 상태 | Method | Path | 인증 | 설명 |
| --- | --- | --- | --- | --- |
| 구현 | GET | `/api/styles` | 공개 | `id, name, slug, sortOrder, isActive, workCount` |
| 구현 | GET | `/api/tags/suggest?with=` | 공개 | 최대 5개 `{tag, count}` |
| 구현 | GET | `/api/works` | 공개 | `style, tags, sort, cursor, limit`. `sort=recent`(기본)·`rating`(20경기↑) |
| 구현 | GET | `/api/works/{workId}` | 공개, Cookie 선택 | 상세 + `isMine` + Rating |
| 구현 | GET | `/api/works/{workId}/download` | 공개 | Presigned URL로 `302` |
| 구현 | GET | `/api/works/{workId}/provenance` | 공개 | WorkRegistry 요청·tx·confirmation·온체인 workId |
| 구현 | POST | `/api/works` | USER + CSRF | `UPLOAD_PENDING` 생성 + Presigned PUT(15분) |
| 구현 | POST | `/api/works/{workId}/upload-complete` | 소유자 + CSRF | 검증 후 AI Job 생성. 끝 상태는 `AI_ANALYSIS_ENABLED` 에 따라 갈린다(아래). 멱등 |
| 구현 | POST | `/api/works/{workId}/upload-url` | 소유자 + CSRF | Presigned PUT 재발급. 15분이 지나 업로드가 끊겼을 때 |
| 구현 | GET | `/api/users/me/works` | USER | `tab=submitted\|archive`, `page`(1부터), `size`(기본 10·최대 50), `filter`, `style` |
| 구현 | PATCH | `/api/users/me/works/{workId}` | 소유자 + CSRF | `description`·`hashtags`·`promptVisibility`·`promptPriceRaw` **부분 수정**. 보낸 키만 바꾼다 |
| 구현 | POST | `/api/users/me/works/{workId}/hidden` | 소유자 + CSRF | `{isHidden}` → 본인 `ACTIVE` 작품 숨김/재공개 |
| 예정 | GET | `/api/works/{workId}/prompt` | 소유자/열람권 | 비공개 prompt 원문 |
| 구현 | GET | `/api/works/{workId}/provenance` | 공개 | WorkRegistry 온체인 등록 내역. `txHash`·`contractAddress`·`blockNumber`·확정 수 |
| 구현 | GET | `/api/works/{workId}/analysis` | 소유자 | 최신 AI 분석 job 상태, 적용 태그, 재시도 가능 여부 + **`classification` 블록** |
| 구현 | POST | `/api/works/{workId}/analysis/retry` | 소유자 + CSRF | 최종 실패 Job에 새 revision 생성. `202` 반환 |

`GET /api/works/{workId}/analysis` 의 **`classification`** 은 등록 화면이 읽는 블록이다
(프론트 `ClassificationSchema` 와 칸이 1:1). 위쪽 칸들은 운영 진단용이고, 이쪽은
「대표 화풍이 무엇이고 얼마나 확신하나」만 담는다. **폴링 대상을 하나로 두려고** 한 응답에 넣었다 —
화면이 「분석 끝났나(`jobStatus`)」와 「결과가 뭔가(`classification`)」를 한 번에 묻는다.

지금의 한계: `candidates` 는 늘 빈 배열이고(대표 외 후보를 저장하지 않는다),
`styleChangeLeft` 는 1 고정이며(변경 횟수 컬럼이 없다), `safety.verdict` 는 사실상 늘 `review` 다
(`engine=clip` 에 판정기가 없다). **공개 게이트로 쓰면 모든 작품이 보류된다.**

업로드는 3단계다. `POST /api/works` → 브라우저가 Presigned URL로 직접 `PUT` →
`POST /api/works/{workId}/upload-complete`. 서버에 multipart를 보내지 않는다.
허용은 PNG/JPEG/WebP, 최대 10MB, 짧은 변 1024px 이상이다.

**`upload-complete` 의 끝 상태는 `AI_ANALYSIS_ENABLED` 에 따라 갈린다.**

| 스위치 | `status` | AI Job | 온체인 등록 |
| --- | --- | --- | --- |
| `true` | `ANALYSIS_PENDING` | `QUEUED` → 워커가 FastAPI `/analyze` | 판정이 `allow` 로 `ACTIVE` 가 된 건만 |
| `false` | `ACTIVE` | `SUCCEEDED` (`tagger_model`·`moderator_model` = `disabled`) | **안 된다** |

Job 을 넣는 쪽은 스위치와 무관하게 늘 돌고 꺼내는 쪽(`AiAnalysisWorker`)만
`@ConditionalOnProperty(aicc.ai.enabled=true)` 다. 그래서 `false` 에서 그냥 두면 작품이
`ANALYSIS_PENDING` 에 영구히 갇히고, 갤러리·투표·랭킹이 전부 `status = 'ACTIVE'` 를 보므로
아무 데도 나오지 않는다. 태그는 비지 않는다 — 1단계에서 사용자가 고른 대표 화풍과 해시태그가
`TagSource.USER` 로 이미 저장돼 있고 AI 는 그것을 덮어쓰는 쪽이다.

`false` 에서 온체인 등록이 안 되는 것은 `WorkRegistrationRequestTransaction` 이 대표 화풍 Tag 의
`source` 가 `AI` 인 작품만 후보로 잡기 때문이다. 사용자가 스스로 선언한 화풍을 `WorkRegistry` 에
기록할 수는 없다. 이 경로는 **ML 없이 도는 로컬·데모용**이다.

### 3.4 평가 · 랭킹

| 상태 | Method | Path | 인증 | 설명 |
| --- | --- | --- | --- | --- |
| 구현 | GET | `/api/play/demo?count=3` | 공개 | 체험 Pair. DB 기록 없음 |
| 구현 | GET | `/api/play/availability` | USER | 스타일별 후보 수·최대 Pair·가능 여부 |
| 구현 | GET | `/api/play/today` | USER | KST 기준 오늘 투표 수와 토큰 현황 |
| 구현 | POST | `/api/play/start` | USER + CSRF | `{styleId, mode, targetPairs}` → Redis TTL 세션 |
| 구현 | GET | `/api/play/{sessionId}/next?count=3` | USER | 미소비 Pair 재사용 + 부족분 발급 |
| 구현 | POST | `/api/play/{sessionId}/pick` | USER + CSRF | `{pairId, winnerId, elapsedMs}` → `{donePairs}` |
| 구현 | POST | `/api/play/{sessionId}/finish` | USER + CSRF | 세션 완료 + 멱등 보상 청구 |
| 구현 | GET | `/api/works/{workId}/rating` | 공개 | Rating·경기 수·승률·티어 |
| 구현 | GET | `/api/rankings/works` | 공개 | 스타일별 작품 랭킹(20경기↑), cursor |
| 구현 | GET | `/api/rankings/creators` | 공개 | 상위 3작 평균 |
| 구현 | GET | `/api/rankings/monthly/works` | 공개 | `style`, `month`(생략 시 이번 달), `cursor`, `limit`. **그 달 경기만으로 1000부터 다시 계산한 Elo** |
| 구현 | GET | `/api/rankings/monthly/creators` | 공개 | 같은 규칙의 창작자 월별 랭킹. 상위 3작 평균 |
| 구현 | GET | `/api/rankings/me` | USER | 내 최고 작품 순위와 남은 경기 수 |
| 예정 | POST | `/api/games/sets` · `/{setId}/answers` · `/{setId}/finish` | USER + CSRF | 안목 게임 |
| 예정 | GET | `/api/seasons` · `/api/seasons/{id}` · `/{id}/rankings` | 공개 | 시즌·확정 순위 |

`start.mode`는 `RECOMMENDED | RECENT | TOP`, `targetPairs`는 1~20 또는 `null`(계속 모드)이다.
`next`의 블라인드 작품은 `workId, mediumUrl, width, height`만 포함한다.
`finish`는 `pairsDone, tokensEarned, tokenBalance, withheldReason, picked`를 반환한다.
`withheldReason`은 `REWARD_NOT_CONNECTED | WALLET_NOT_LINKED | REWARD_PENDING |
DAILY_REWARD_CAP_EXCEEDED | REWARD_FAILED | REWARD_STATUS_UNKNOWN | null`이며,
지급이 확정됐거나 보상이 없는 빈 세션이면 `null`이다.
`tokenBalance`는 **온체인 `balanceOf` 미연동으로 현재 항상 `0`** 이다.

`rankings/monthly/works`는 누적 랭킹과 **세는 값이 다르다.** 저장된 Rating을 읽지 않고
그 달 경기를 재생해 1000부터 다시 계산한다 — 체인에 봉인되는 `rankingHash`와 같은 규칙이다.
응답에 `month`와 `ongoing`(진행 중인 달인지)이 함께 온다.
창작자 월별도 같은 규칙으로 들어왔다(#167).

### 3.5 AI Studio (이미지 생성)

생성은 HTTP가 아니라 **큐로 나간다.** Spring이 토큰을 잡아두고 `gpu_queue`에 발행하면
GPU 워커가 꺼내 그림을 그리고 `gpu_result_queue`로 돌려준다. 계약 전체는 §5에 있다.

| 상태 | Method | Path | 인증 | 설명 |
| --- | --- | --- | --- | --- |
| 구현 | GET | `/api/studio/models` | USER | 고를 수 있는 모델. `studio_models` 시드가 정본 |
| 구현 | POST | `/api/studio/generate` | USER + CSRF | `{modelId, prompt, negativePrompt, aspect, resolution}` → `202` + `jobId` |
| 구현 | GET | `/api/studio/jobs/{jobId}` | 소유자 | 2초 간격 폴링. **남의 job은 `404`** — `403`이면 그 id가 있다는 사실이 샌다 |
| 구현 | GET | `/api/studio/creations` | USER | **오늘(KST) 만든** 그림 목록. **배열 하나**로 나간다 — 화면 스키마에 커서 칸이 없다 |
| 구현 | POST | `/api/studio/classify` | USER + CSRF | `multipart/form-data`의 `file` → 출품 전 대표 화풍 미리보기. **아무것도 저장하지 않는다** |
| 예정 | POST | `/api/studio/jobs/{jobId}/settle` | 소유자 + CSRF | 생성 후 토큰 정산 |
| 예정 | POST | `/api/studio/upload` · `/works/{id}/classification` · `/works/{id}/submit` | USER + CSRF | 생성물 등록 흐름 |

`classify`는 출품 전이라 객체 주소가 없어 파일을 그대로 받는다. 응답은
`GET /api/works/{workId}/analysis`의 `classification`과 같은 모양이고, AI를 끈 환경에서는
`503 AI_ANALYSIS_UNAVAILABLE`이다. 결과는 이미지 sha256으로 캐시에 남아 출품 뒤 워커가
집어 가므로 같은 그림을 두 번 분석하지 않는다.

`generate`는 **토큰을 잡아두기만 하고 차감은 결과가 온 뒤에 한다.** 먼저 태우면
실패했을 때 돌려줄 방법이 없다. 데드라인은 **90초**이고 FE 폴링 상한(120초)보다
반드시 짧아야 한다 — 넘기면 리퍼가 홀드를 푼다.

`creations` 는 **오늘(KST) 만든 것만** 준다. 경계는 투표의 「오늘」(`PlayService`)과 같은
KST 자정이다 — 한 화면에서 어제 만든 그림과 오늘 받은 토큰의 기준일이 다르면 설명할 수 없다.

`creations` 의 `submitted` 는 **`artworks.hidden` 의 반대**다. 생성 성공 시
`StudioGeneratedArtworkAdapter` 가 작품을 만들면서 곧바로 숨긴다 — 출품 전에 공개해 두면
`GET /api/works/{id}/download` 가 permitAll 이라 순차 id 를 찍어 본 제3자가 원본을 가져간다.
작품이 지워진 잡(`artwork_id` 가 `ON DELETE SET NULL` 로 비워진 것)은 목록에서 뺀다.
내보내면 `workId` 가 null 이 되어 화면이 **목록 전체를** 버린다.

치수·스텝·cfg는 보내지 않는다. `modelId`·`aspect`·`resolution`만 주면 AI 서버의
레지스트리가 정한다. 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.

### 3.8 토큰 잔액과 AI 가이드 (2026-09-21 추가)

스튜디오 화면 두 곳이 끊겨 있던 것을 닫았다. 계획은
[스튜디오_API_연동_계획.md](스튜디오_API_연동_계획.md) 다.

#### `GET /api/tokens/balance` — USER

```jsonc
{ "balance": 12, "held": 3, "available": 9, "provider": "chain",
  "asOf": "2026-09-21T10:40:00Z" }
```

| 칸 | 뜻 |
| --- | --- |
| `balance` | 온체인 `balanceOf`. **모르면 `null`** (지갑 미연결·주소 미설정) |
| `held` | 생성 중 잡아둔 합계. 홀드는 30분 뒤 스스로 풀린다 |
| `available` | `balance - held`. 화면이 빼지 않는다 — 다른 탭에서 동시에 만들면 어긋난다 |
| `provider` | `chain` \| `none` |

**`null` 과 0 은 다르다.** 0 은 「없다」, `null` 은 「모른다」다. 지갑을 연결하지 않은
사람에게 「0 T · 토큰 부족」이라고 하면 투표하러 보내는데, 정작 할 일은 지갑 연결이다.

**RPC 장애는 503 이다.** 「모른다」로 뭉개지 않는다 — 스튜디오가 이 값으로 만들기 버튼을
잠그므로, 뭉개면 장애 동안 유료 게이트가 사라진다. 프로필·지갑 화면은 계속
`TokenBalanceReader`(실패 시 0)를 쓴다. 그쪽은 표시 전용이라 판정이 달라도 된다.

> **`/api/users/me` 에 `tokenBalance` 를 얹지 않는다.** 그 경로는 모든 화면이 세션
> 판정에 쓰는데 거기에 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다
> ([API_연결_계획.md](API_연결_계획.md) §2.3 의 결정).

#### `/api/coach/*` 5종 — USER (+ POST 는 CSRF)

AI 서버 `/coach/*` 로 **그대로 통과**시키는 프록시다. 저장하지 않고 가공하지 않는다.
계약과 응답 모양은 [coaching-api.md](coaching-api.md) 가 정본이다.

| 경로 | 메서드 | ML 로 | LLM |
| --- | --- | --- | :---: |
| `/api/coach/taxonomy?category=` | GET | `/coach/taxonomy` | — |
| `/api/coach/parse` | POST | `/coach/parse` | ● |
| `/api/coach/classify` | POST | `/coach/classify` | ● |
| `/api/coach/subject-count` | POST | `/coach/subject-count` | ● |
| `/api/coach/assemble` | POST | `/coach/assemble` | — |

응답은 다른 API 와 같은 `{data:…}` 봉투에 담는다. **몸통은 ML 이 준 JSON 그대로**이고
키 이름을 바꾸지 않는다 — 스네이크케이스(`value_en`·`asked_axis`)가 그대로 나간다.

LLM 을 타는 셋은 Ollama 가 있어야 한다. `ml` 컨테이너에는 없으므로
**지금은 503 이 정상 동작**이다([NEXT-ACTIONS.md](../06_Infra/NEXT-ACTIONS.md) P1-3).
`taxonomy`·`assemble` 둘은 LLM 을 안 타므로 바로 동작한다.

### 3.6 아직 Controller가 없는 나머지

| 영역 | 대표 경로 | 비고 |
| --- | --- | --- |
| 내 페이지 | `/api/users/me` 응답 확장 (`tokenBalance`·성적·최근 작품) | FE는 `/api/me/profile` 계열을 부른다 — §7.3 |
| 토큰·구매 | ~~`/api/tokens/balance`~~, `/api/tokens/transactions`, `/api/works/{id}/prompt-purchases` | **잔액은 2026-09-21 구현됨 — §3.8.** 나머지 둘은 아직 |
| 멘토링 | `/api/mentoring/questions`, `/{id}/answers`, `/{id}/adoption` | FE는 `/api/mentorings` 사용 중 — §7 |
| 검증 | `/api/ranking-snapshots/{id}/verification`, `/api/votes/{id}/proof`, `/api/chain/sign-payload`, `/api/chain/relay` | |
| 관리자 | `/api/admin/topics`, `/{id}/publish` | 작품 검수 2종은 2026-09-21 구현. 나머지는 §7 |
| Topic | `/api/topics/**` | 2026-09-14 결정으로 보류 |

### 3.7 로컬 전용 화면·진단

`@Profile("local")`이다. 배포 스택은 `prod` 프로파일로 뜨므로 **서버에는 경로 자체가 없다.**

| Path | 용도 |
| --- | --- |
| `GET /dev/auth-test` | 로그인·닉네임·작품 업로드 수동 검증 |
| `GET /dev/blockchain-test` | MetaMask 지갑 연결, 가입 보상과 실제 작품 provenance 조회 |
| `GET /dev/play-test` | 실제 `/api/play/**` 투표→완료→보상 파이프라인 |
| `GET /dev/studio/ping` | GPU 큐 왕복 1회(`ops.health`). 터널·브로커·워커·AI 네 구간을 한 번에 본다 |
| `GET /dev/studio/models-diff` | AI 레지스트리 카탈로그와 `studio_models` 시드 대조 |
| `GET /dev/assets/test-ui.css` | 위 화면들이 쓰는 스타일 |

`/dev/studio/ping`은 큐에 발행하는 경로를 여는 것이라 로컬에만 둔다.
**서버에서 같은 확인을 하려면** `06_Infra/scripts/queue-check.sh --env dev`를 쓴다.

---

## 4. ML API 명세 (FastAPI)

Base: `http://ml:8000` · 문서 UI: `/docs` · 스키마 버전: `0.2` (`config.SCHEMA_VERSION`)

- **DB에 직접 붙지 않는다.** compose가 접속정보를 주지 않는다.
- 인증은 `X-Internal-Key` header 하나다. `INTERNAL_KEY`가 빈 값이면 인증이 꺼진다 —
  **운영에서는 반드시 채운다.** 불일치 시 `401 {"detail": "invalid internal key"}`.
- 오류 본문은 FastAPI 기본형 `{"detail": "..."}`이며 Backend의 envelope와 다르다.

### 4.1 전체 목록

| Method | Path | 인증 | 설명 |
| --- | --- | --- | --- |
| GET | `/health` | 없음 | 생존·모델 적재·LLM 설정 |
| GET | `/vocabulary` | 없음 | 닫힌 태그 어휘 전체 |
| POST | `/analyze` | **필요** | 이미지 1장 태깅 + 유해 판정 |
| GET | `/coach/taxonomy?category=` | 없음 | 코칭 기준·선택지 (화면 렌더용) |
| GET | `/coach/dictionary` | 없음 | 코칭 상수 원본 |
| POST | `/coach/parse` | **필요** | 첫 한국어 입력 분석 |
| POST | `/coach/classify` | **필요** | 답변 한 줄 4갈래 분류 |
| POST | `/coach/subject-count` | **필요** | 주어를 개수에 맞춰 재번역 |
| POST | `/coach/assemble` | 없음 | 프롬프트 조립 (LLM 미사용) |
| GET | `/models` | 없음 | 생성 모델 카탈로그. 비율·해상도·고정값·**가중치 준비 여부** |
| POST | `/generate` | **필요** | 프롬프트 → 이미지 → MinIO. `object_key`만 회신 |
| GET | `/generate/health` | 없음 | 생성 백엔드(SD 서버) 생존 |

> 태깅 라우터에는 prefix가 없고 코칭만 `/coach`를 쓴다. 명명이 갈린다 — §7 참조.

> **생성 3종은 `ENABLE_GENERATION=true`일 때만 등록된다**(`05_ML/app.py`).
> 배포 스택의 `ml` 컨테이너(CPU 2GB)에는 그릴 것이 없어 꺼져 있고, GPU 서버에서만 켠다.
> 그래서 Spring은 이 셋을 HTTP로 부르지 않는다 — **큐를 거친다**(§5).

### 4.2 `GET /health`

```json
{
  "ok": true,
  "schema_version": "0.2",
  "backend": "mock",
  "loaded": false,
  "llm": { "url": "http://localhost:11434", "model": "qwen2.5:7b" }
}
```

`loaded`는 모델이 실제로 메모리에 올라왔는지다. 태거는 **첫 요청 때** 적재한다 —
기동 시 올리면 모델이 없을 때 서버가 아예 뜨지 않는다.

### 4.3 `GET /vocabulary`

BE가 `Tag` 테이블을 채우고 편집 화면을 그릴 때 쓰는 전부다.

```json
{
  "version": "0.2",
  "axes": [
    {
      "name": "style", "ko": "화풍", "purpose": "월드컵 매칭",
      "editable": false, "max_tags": 1, "min_tags": 1, "min_confidence": 0.0,
      "entries": [{ "code": "style-1", "ko": "사실적", "order": 0 }]
    }
  ],
  "moderation": {
    "categories": [{ "code": "sexual", "ko": "선정성" }],
    "decisions": ["allow", "review", "block"],
    "review_threshold": 0.5, "block_threshold": 0.85,
    "editable": false, "public": false
  }
}
```

| 축 | 개수 | 용도 | 상한 | 편집 |
| --- | ---: | --- | --- | --- |
| `style` 화풍 | 7 | 월드컵 매칭 | 1개 · 최소 1개 필수 | **불가** |
| `subject` 주제 | 상위 9·하위 23 | 추천 | 상위 2개·하위 2개 | 가능 |
| `mood` 분위기 | 9 | 추천 | 2개 | 가능 |
| 유해 | 2 | 게이트 | — | 불가 · 비공개 |

**`editable=false`인 축은 편집 화면에 띄우면 안 된다.** 화풍은 매칭 기준이라
사용자가 바꾸면 약한 칸으로 옮길 수 있다. 유해는 사용자에게 보이지 않는다.

### 4.4 `POST /analyze`

`Content-Type: multipart/form-data`

| 필드 | 위치 | 필수 | 설명 |
| --- | --- | --- | --- |
| `file` | form | 택1 | 이미지 binary. **테스트용** |
| `image_url` | form | 택1 | 외부 AI 서버에서도 접근 가능한 public presigned URL. **기본 경로** |
| `artwork_id` | form | 아니오 | 응답에 그대로 echo |
| `_fail` | query | 아니오 | `tagging` \| `moderation`. BE 오류 경로 테스트용 |
| `_delay_ms` | query | 아니오 | 0~60000. 지연 강제 |

`file`과 `image_url` 중 하나는 반드시 있어야 한다. 업로드로 받으면 같은 이미지가
망을 두 번 흐르므로 **`image_url`이 기본**이다.

`http://minio:9000/...` 같은 Docker 내부 주소는 외부 GPU 서버에서 접근할 수 없다. 처음부터 nginx를 통해 노출되는 `MINIO_PUBLIC_ENDPOINT` 기반의 짧은 TTL presigned GET URL을 전달한다.

**200**

```json
{
  "schema_version": "0.2",
  "artwork_id": "a_8421",
  "tags": {
    "style":   [{ "code": "style-5", "confidence": 0.93 }],
    "subject": [{ "code": "subject-4", "confidence": 0.74 }],
    "mood":    []
  },
  "tagging":    { "status": "ok", "error": null },
  "moderation": { "status": "ok", "decision": "allow",
                  "scores": { "sexual": 0.02, "violence": 0.11 }, "flags": [] },
  "model": { "tagger": "openai/clip-vit-large-patch14", "moderator": "none" },
  "free_tags": [],
  "free_parent": null,
  "free_tags_en": [],
  "elapsed_ms": 680,
  "mock": false
}
```

`free_tags_en`은 자유 태그 번역 문제를 진단하는 필드다. Backend는 DTO로 수신하지만 별도 검색·Tag 테이블에는 저장하지 않고 원본 분석 응답에만 보존한다. 픽셀 아트의 정식 vocabulary code는 `style-9`이며 빠진 `style-7`, `style-8`을 재사용하지 않는다.

| 오류 | 조건 |
| ---: | --- |
| 400 | `file`·`image_url` 둘 다 없음, 또는 빈 이미지 |
| 401 | `X-Internal-Key` 불일치 |
| 502 | 이미지를 가져오지 못함 |

**실패는 두 갈래로 나뉜다. 같이 묶으면 안 된다.**

| 상황 | 응답 | BE가 할 일 |
| --- | --- | --- |
| 태그 실패 | `tagging.status="failed"`, 태그 빈 배열 | **등록 통과.** 나중에 재요청 |
| 유해 실패 | `moderation.status="failed"`, `decision="review"` | **공개 보류.** 관리자 대기열로 |

유해 판별은 아직 외부 API(Rekognition)에 연결되지 않았으므로 현재는 **항상**
`status="failed"`, `decision="review"`를 반환한다. `decision`은 실패해도 비우지 않는다.

### 4.5 `GET /coach/taxonomy?category=`

`category`를 주면 그 주제에 안 맞는 기준과 선택지를 걸러 준다. 모르는 값이면 `400`이다.

```json
{
  "categories": ["..."],
  "axis_ko": {},
  "order": ["subject", "..."],
  "axes": [
    { "name": "light", "ko": "빛", "question": "…", "why": "…",
      "priority": 1, "options": [] }
  ],
  "known_hard": {},
  "vague_ko": []
}
```

**어휘를 화면에 박아두면 서버와 어긋난다.** `/vocabulary`와 같은 이유다.

### 4.6 `GET /coach/dictionary`

프로토타입이 쓰던 모양 그대로의 상수다.
`{DICT, QUESTIONS, ORDER, SLOT, KNOWN_HARD, VAGUE_KO, CATEGORIES, AXIS_KO}`.
`/coach/taxonomy`가 화면용 가공본이고 이쪽이 날것이다. 정본은 `coaching/taxonomy.py`다.

### 4.7 `POST /coach/parse`

```json
{ "text": "귀여운 강아지 세 마리 그려줘" }
```

**200**

```json
{
  "axes": {
    "subject": { "level": 2, "value_ko": "강아지", "value_en": "a dog", "subject_count": 3 },
    "light":   { "level": 0, "value_ko": null }
  },
  "category": "animal",
  "notes": [],
  "meters": [{ "total_ms": 1820.4, "load_ms": null, "prompt_eval_ms": 210.0,
               "eval_ms": 1580.0, "prompt_tokens": 940, "eval_tokens": 88,
               "model": "qwen2.5:7b" }]
}
```

`level`은 0·1·2다. `subject.value_en`에 한국어가 남으면 **폐기하고 `notes`에 남긴다** —
주제가 비면 프롬프트 자체가 성립하지 않으므로 다른 축보다 치명적이다.
LLM 호출 실패는 `502`다.

### 4.8 `POST /coach/classify`

```json
{ "text": "손가락이 이상해요", "asked_axis": "detail", "allow_askback": true }
```

**200**

```json
{
  "hard_limit": "hands", "axis": null, "entry": null, "extra": "",
  "direction": true, "askback": null,
  "original": "손가락이 이상해요",
  "notes": ["한계 키 교정 hand -> hands"],
  "meter": {}
}
```

네 갈래는 A 알려진 한계(`hard_limit`) · B 사전 매칭(`entry`) · C 번역(`extra`) ·
D 되묻기 생성(`askback`)이다.

모델 출력은 **코드로 교차 검증**한다. 버린 이유는 `notes`에 남는다 —
조용히 버리면 품질이 나빠져도 모른다.

### 4.9 `POST /coach/subject-count`

```json
{ "value_ko": "강아지", "count_ko": "셋" }
```

**200** — `{"en": "three dogs", "meter": {}}`

「a dog … There are three of them」처럼 모순된 문장을 보내면 모델이 주어를 따라
한 마리를 그린다. 그래서 주어 자체를 복수로 만든다. 복수형이 불규칙해서
(person/people, sheep/sheep) 코드로는 틀린다.

### 4.10 `POST /coach/assemble`

**LLM을 부르지 않는 순수 함수다.** 빠르고 늘 같은 답이며 인증을 걸지 않는다.

```json
{ "axes": {}, "prompt_style": "narrative" }
```

`prompt_style`은 `narrative | keyword`다.

**200** — `{"prompt": "...", "parts": {}, "style": {}, "unslotted": [], "warnings": []}`

`unslotted`가 비어 있지 않으면 `warnings`가 붙는다. SLOT에 없는 기준은
**문장에서 조용히 사라지므로** 알려야 한다.

### 4.11 ML 환경변수

| 변수 | 기본값 | 설명 |
| --- | --- | --- |
| `INTERNAL_KEY` | (없음) | `X-Internal-Key` 검사. 빈 값이면 인증 없음 |
| `MODEL_BACKEND` | `clip` | `mock`이면 모델 없이 같은 모양의 답 |
| `CLIP_MODEL` | `openai/clip-vit-large-patch14` | CPU 2GB면 `...-base-patch32` |
| `MINIO_ENDPOINT` | (없음) | 이미지를 주소로 받을 때 |
| `DOWNLOAD_TIMEOUT` | `10` | 이미지 다운로드 timeout(초) |
| `ALLOW_CORS` | (없음) | `1`이면 CORS 개방. **개발 전용** |
| `OLLAMA_URL` | `http://localhost:11434` | 코칭 LLM |
| `OLLAMA_MODEL` | `qwen2.5:7b` | 〃 |
| `OLLAMA_TIMEOUT` | `120` | 〃 (초) |

> ⚠️ compose 기본값은 `mock`이어야 한다. `clip`으로 두면 2GB 컨테이너에서
> ViT-L/14(1.7GB)를 받다 죽고 배포 Verify가 실패해 자동 롤백이 돈다.
> 현재 `docker-compose.yml`은 `MODEL_BACKEND: ${ML_BACKEND:-mock}`으로 맞춰져 있다.

---

## 5. GPU 작업 큐 계약 (AMQP)

**EC2 → GPU 방향이 교육망에서 막혀 있다**(`Connection timed out` 실측). 그래서 Spring이
AI 서버를 HTTP로 부르지 못하고, **GPU 서버가 EC2의 큐에서 꺼내오는** 방향으로만 붙는다.
터널이 끊겨도 요청은 큐에 쌓였다가 이어서 처리된다 — 생성이 초 단위가 아니라 **8.6초**라
이 점이 중요하다.

정본은 [`05_ML/worker/README.md`](../05_ML/worker/README.md)이고 여기는 요약이다.

### 5.1 큐

| | 이름 (dev / prod) | 누가 |
| --- | --- | --- |
| 작업 | `gpu_queue` / `gpu_queue_prod` | **Spring이 넣고**, GPU 워커가 꺼낸다 |
| 결과 | `gpu_result_queue` / `gpu_result_queue_prod` | GPU 워커가 넣고, **Spring이 꺼낸다** |

둘 다 `durable`, 결과는 `delivery_mode=2`. **큐의 소유자는 EC2다.** 워커 계정
(`gpuworker`)은 `DECLARE_QUEUES=0`이라 만들지 않는다 — 이미 있는 큐를 인자가 다른 채로
재선언하면 `406 PRECONDITION_FAILED`가 나고 재접속 루프가 영원히 돈다.

> ⚠️ 워커 권한에서 write 범위를 `^gpu_`로만 주면 **발행이 전부 막힌다.** 기본 exchange로
> 발행할 때 RabbitMQ는 큐가 아니라 `amq.default` exchange의 write를 검사한다.
> `set_permissions -p / gpuworker '^gpu_' '^(gpu_.*|amq[.]default)$' '^gpu_'`

### 5.2 작업 메시지 (Spring → 워커)

```json
{ "job_id": "3f2a…", "type": "image.generate",
  "deadline_at": 1789700000000,
  "output_key": "works/42/3f2a….png",
  "payload": { "prompt": "a watercolor cat", "negative_prompt": "",
               "model_id": "sdxl-base", "aspect": "16:9",
               "resolution": 1024, "seed": -1 } }
```

`correlation_id`에도 `job_id`를 싣는다. 본문에 없으면 워커가 그걸 쓴다.
`reply_to`를 채우면 결과가 결과 큐 대신 **거기로** 간다 — `/dev/studio/ping`이 그 방식이다.

**`deadline_at`을 반드시 채운다.** 터널이 한참 끊겼다 붙으면 밀린 메시지가 쏟아지는데,
사용자는 이미 화면을 떠났고 GPU는 그걸 전부 태운다. 시작 직전에 한 번 보는 것이
유일한 방어선이다. 지났으면 GPU를 쓰지 않고 즉시 `EXPIRED`로 회신한다.

### 5.3 `type` — 05_ML 엔드포인트와 1:1

| type | 하는 일 | Spring 배선 |
| --- | --- | --- |
| `image.generate` | 프롬프트 → 이미지 → MinIO | `AmqpGpuJobPublisher` |
| `ops.health` | 살아 있는지 | `GpuQueueProbe` (로컬 전용 화면) |
| `meta.models` | 모델 카탈로그 | `GpuQueueProbe` (models-diff) |
| `image.analyze` | 이미지 → 태그 + 유해 판정 | 미배선 — 현재는 `ml` 컨테이너로 HTTP |
| `coach.*` 6종 · `meta.vocabulary` · `meta.taxonomy` · `meta.dictionary` | 코칭·사전 | 미배선 |

`payload`는 **05_ML의 HTTP 본문과 같다.** 큐는 전송 수단일 뿐이고 계약의 정본은 HTTP다.
모르는 `type`이면 `UNSUPPORTED_TYPE`으로 회신한다.

### 5.4 결과 메시지 (워커 → Spring)

```json
{ "job_id": "3f2a…", "type": "image.generate", "status": "success",
  "result": { "images": [{ "object_key": "works/42/3f2a….png", "url": "",
                           "bytes": 305251, "seed": 42 }] },
  "error_code": null, "message": null, "elapsed_ms": 8612 }
```

`status`는 `success` / `error` 둘뿐이다. 실패면 `result`가 `null`이고 `error_code`가 찬다:
`EXPIRED` · `UNSUPPORTED_TYPE` · `BAD_REQUEST` · `TIMEOUT` · `SD_UNAVAILABLE` ·
`SD_ERROR` · `STORAGE_FAILED` · `INTERNAL`.

**실패해도 재배달하지 않는다.** requeue하면 같은 메시지가 영원히 돌며 GPU를 먹는다.
Spring도 `default-requeue-rejected=false`로 같은 판단을 한다. 대신 리퍼가 데드라인에
홀드를 푼다. ack는 **DB 커밋 뒤**에 난다(`StudioResultListener`).

**`url`은 항상 비어 있다.** presigned URL은 서명에 host가 들어가는데, GPU 서버는 MinIO를
터널(`127.0.0.1:9010`)로 보므로 그 주소로 서명하면 받는 쪽에서 안 열린다.
**키만 주고 URL은 화면 수명을 아는 Spring이 만든다.**

### 5.5 이미지는 큐로 다니지 않는다

실측이다. 1024² PNG 한 장이 1,275,519 B이고 base64로 감싸면 1.33배다. 지금 설계의
결과 메시지는 **544 B**이므로 3,126배 차이가 난다. 대역폭이 문제가 아니라,
**브로커 메모리 워터마크를 넘기면 `connection.blocked`으로 발행자가 전부 멈춘다** —
이미지와 무관한 태깅·코칭까지. 메시지에는 키만 싣는다.

### 5.6 확인 방법

```bash
bash 06_Infra/scripts/queue-check.sh --env dev   # 0 정상 · 1 소비자 0 · 2 적체
```

`gpu_queue`와 `gpu_result_queue` 양쪽 **소비자가 1**이어야 파이프라인이 닫힌 것이다.
Jenkins의 `a302-queue-watch` Job이 15분마다 같은 검사를 돌린다.

---

## 6. Node listener 계약 (참조)

Spring이 내부망에서 직접 호출한다. nginx를 거치지 않으므로 `/chain` 접두사가 없다.
인증은 `X-Internal-Api-Key` header다.

| Method | Path | 호출 주체 | 현재 Spring 배선 |
| --- | --- | --- | --- |
| GET | `/ops/health` | 운영 | — |
| POST | `/ops/reward/accrued` | Spring | `RestChainListenerClient` |
| POST | `/ops/reward/session-claim` | Spring | `RestChainListenerClient` |
| POST | `/ops/reward/game` | Spring | 미배선 (안목 게임 미구현) |
| POST | `/ops/season/seal` | Spring | 미배선 |
| POST | `/ops/checkpoint/seal` | Spring | 미배선 |
| POST | `/ops/work/register` | Spring | `RestChainListenerClient` |
| POST | `/ops/mentoring/release` | Spring | 미배선 |
| GET | `/ops/tx/{txHash}` | 내부 운영 | — |
| POST | `/internal/chain/confirmed` | **listener → Spring** | **미구현** — §7 |

`/chain/read/*`는 2026-09-11 결정으로 폐쇄됐다. nginx에 `/chain` location이 없어
외부에서는 도달할 수 없다. 상세는 [Chain API 명세 v2](../03_Chain/docs/Chain_API_명세_v2.md).

---

## 7. 명세 불일치 현황 (2026-09-21 점검)

중간 점검에서 확인한 항목이다. **문서만 고쳐서는 닫히지 않는 것**을 위에 둔다.

### 7.1 서비스 간 계약이 실제로 끊긴 곳

| # | 내용 | 근거 |
| --- | --- | --- |
| 1 | listener가 `POST /internal/chain/confirmed`를 호출하지만 Spring에 Controller가 없고 `/internal/**`은 `denyAll()`이다. 시즌·체크포인트 봉인 확정 알림이 전부 실패한다 | `03_Chain/listener/src/confirmWatcher.js:22`, `02_Backend/app/.../SecurityConfig.java:72` |
| 4 | listener가 `/chain/read`를 여전히 mount한다. 폐쇄 결정과 코드가 어긋난다. nginx가 막고 있어 외부 영향은 없지만 코드가 결정을 반영하지 않았다 | `03_Chain/listener/src/index.js:38` |
| 9 | `image.analyze`가 큐를 타지 않는다. Spring은 `ml` 컨테이너로 HTTP를 보내는데 **배포 스택에 `ml`이 뜨지 않는다**(`CHECK_SERVICES`). `AI_ANALYSIS_ENABLED=false`면 분석이 시작되지 않고, `true`면 붙을 곳이 없다 | `06_Infra/scripts/lib.sh`, §5.3 |

**닫힌 항목** (2026-09-21 확인. §8 규칙에 따라 근거를 남기고 표에서 뺀다)

| # | 내용 | 닫힌 근거 |
| --- | --- | --- |
| 2 | Spring이 ML을 전혀 호출하지 않는다 | `RestAiAnalysisClient` · `AiAnalysisWorker` · `AiVocabularySyncService` 추가 |
| 3 | 설정 키 이름이 `AI_BASE_URL` / `ML_BASE_URL`로 갈린다 | 양쪽 다 `ML_BASE_URL`로 맞춰짐 (`application.yml` `aicc.ai.base-url`) |

### 7.2 문서 간 불일치

| # | 내용 |
| --- | --- |
| 5 | `integration-design.md`의 AI 계약은 비동기 job(`POST /internal/v1/tagging-jobs`, `GET .../{jobId}`)인데 실제 ML은 동기 `POST /analyze` 하나다. 같은 문서가 "FastAPI 코드는 현재 체크아웃에 없다"고 적고 있으나 `05_ML/`은 존재한다 |
| 6 | ~~잔액 조회 경로가 둘이다~~ **2026-09-21 닫힘.** Backend 명세 §4.7의 `GET /api/tokens/balance`로 확정하고 구현했다(§3.8). Chain 문서의 `/api/me/balance`는 쓰지 않는다 |
| 7 | 내부 API 키 header 이름이 서비스마다 다르다. ML은 `X-Internal-Key`, listener는 `X-Internal-Api-Key`인데 **값은 같은 `INTERNAL_KEY`** 를 쓴다 |
| 8 | `docs/기능목록.md`가 링크한 `docs/functional-spec.md`가 없다 |

### 7.3 FE 호출 경로와 BE 계약의 차이

FE는 MSW mock으로 동작 중이라 화면은 정상으로 보인다. **실 서버를 붙이는 순간 404가 된다.**
목은 `import.meta.env.DEV`에서만 뜨고 **배포 빌드에는 아예 없다**(`01_Frontend/src/main.tsx`).
그래서 로컬에서는 전부 되고 서버에서만 안 된다.

2026-09-21 dev에서 실제로 터졌다. 로그인은 되는데 **계정 메뉴 4개 중 `내 작품`만** 열렸다.
`GET /api/me/profile`이 404였고, 그때까지 어떤 검사도 이걸 몰랐다.

> **이 표는 손으로 관리하지 않는다.** `06_Infra/scripts/check-contracts.sh` ⑥이 매 빌드마다
> FE의 `request()` 경로와 BE의 `@*Mapping`을 대조한다. 기준 목록은
> `06_Infra/api-contract-baseline.txt`이고, 거기 없는 어긋남이 새로 생기면 배포가 막힌다.
> 2026-09-21 기준 **관리자 제외 23종**이 미구현이다
> (`monthly/creators`·`studio/creations` 가 닫혔다).

| FE가 부르는 경로 | BE 계약 | 판정 |
| --- | --- | --- |
| `/me/profile`, `/me/settings`, `/me/wallet`, `/me/profile-image` | `/api/users/me**` | **FE 수정.** `api-specification.md §5`가 「권장 기준은 이미 구현된 `/api/users/me`」로 확정했다. FE 안에서도 `/users/me/wallet`과 `/me/wallet`을 **둘 다** 쓴다 |
| — 경로를 옮겨도 닫히지 않는 것 | | `/api/users/me` 응답에 `tokenBalance`·성적·최근 작품이 없다. **응답을 넓힌다. 새 경로를 파지 않는다** |
| `/me/wallet`(토큰 내역) | 원장 없음 | `wallet-address-design.md`가 「오프체인 잔액 표를 두지 않는다」로 못박았는데 FE는 `balance·earned·spent·items`를 기대한다. **설계 결정이 먼저다** |
| `/users/{handle}` | 명세에 없음 | `handle`은 명세상 **자체 가입의 로그인 아이디**다(`/api/auth/signup` 본문). 공개 프로필 slug가 아니고, 그 가입 흐름 자체가 미확정이라 채울 값이 없다 |
| `/game/{kind}/start`, `/{id}/quiz`, `/{id}/answer` | `/api/games/sets`, `/answers`, `/finish` | 경로 확정 필요 |
| `/mentorings`, `/mentors`, `/mentorings/{id}/respond` 외 | `/api/mentoring/questions` 계열 | 경로 확정 필요 |
| `/verify/seasons`, `/verify/{slug}/{no}/log` | `/api/seasons`, `/api/ranking-snapshots/{id}/verification` | 경로 확정 필요 |
| `/rankings/monthly/creators` | 명세에 없음 | 작품 쪽은 2026-09-21 구현됨(#167). 창작자 쪽만 남았다 |
| `/users/me/works/{id}/report` | 명세에 없음 | 범위 결정 필요 |
| `/studio/jobs/{id}/settle`, `/studio/upload`, `/works/{id}/classification`, `/works/{id}/submit` | §3.5 예정 | `models`·`generate`·`jobs/{id}`·`creations`·`classify`는 구현됨 |
| `/admin/dashboard`, `/admin/users`, `/admin/styles`, `/admin/style-appeals` | `/api/admin/topics`만 예정 | 관리자 범위 결정 필요. `/admin/works`·`/decide` 는 2026-09-21 구현 — 업로드가 그걸 막고 있었다 |
| `/auth/signup`, `/auth/login`, `/auth/check-id` | §4.1 예정과 일치 | 도입 여부 결정 필요 |

이미 일치하는 것(24종): `/styles`, `/tags/suggest`, `/works`, `/works/{id}`,
`/works/{id}/upload-url`, `/works/{id}/upload-complete`, `/users/me`, `/users/me/wallet`,
`/users/me/works`, `/users/me/works/{id}/hidden`, `/play/**`,
`/rankings/{works,creators,me}`, `/rankings/monthly/works`,
`/studio/models`, `/studio/generate`, `/studio/jobs/{id}`, `/auth/logout`.

### 7.4 화면별 적용 현황 (2026-09-21)

페이지가 실제로 부르는 훅을 따라가 대조한 결과다. **디렉터리 단위로 세면 과대 집계된다** —
`features/account` 를 임포트했다고 그 안의 모든 호출을 쓰는 것이 아니다.

**동작하는 화면 (13)**

| 화면 | 쓰는 API |
| --- | --- |
| 랜딩 | `/play/demo` · `/rankings/works` |
| 갤러리 · 작품 상세 | `/works` · `/works/{id}` · `/styles` · `/tags/suggest` |
| 투표 (시작·진행·완료) | `/play/availability` · `/today` · `/start` · `/{id}/next` · `/{id}/pick` · `/{id}/finish` |
| 랭킹 4종 | `/rankings/works` · `/creators` · `/monthly/works` · `/monthly/creators` |
| 스튜디오 생성 | `/studio/models` · `/generate` · `/jobs/{id}` |
| 스튜디오 결과 · 업로드 | `/studio/creations` |
| 검증 상세 | **백엔드를 거치지 않는다.** viem 으로 체인을 직접 읽는다 |

**막힌 화면 (17)**

| 화면 | 없는 API | 비고 |
| --- | --- | --- |
| ~~내 프로필~~ | ~~`/me/profile`~~ | **2026-09-21 해결.** 별칭으로 동작 중 |
| ~~토큰 내역~~ | ~~`/me/wallet`~~ | **2026-09-21 해결** |
| ~~내 정보~~ | ~~`/me/settings`~~ | **2026-09-21 해결** |
| 토큰 내역 | `/me/wallet` | 원장 설계 미정 |
| 내 정보 | `/me/settings` | `/users/me` 는 된다 |
| 공개 프로필 | `/users/{handle}` | |
| 내 작품 | `/users/me/works/{id}/report` · `/studio/works/{id}/submit` | 목록·숨김·**수정**은 된다 |
| 작품 리포트 | `/users/me/works/{id}/report` | |
| 업로드 확인 | `/studio/works/{id}/classification` · `/submit` | `classify` 와 작품 조회는 된다 |
| 멘토링 6종 | `/mentors` · `/mentorings/**` | 테이블 없음 |
| 게임 2종 | — | 2026-09-22 구현됨(GameController · game_sessions) |
| 검증 목록 | `/verify/seasons` | |
| 가입 | `/auth/signup` | |
| 로그인 | `/auth/login` | **OAuth 는 된다** — 아래 참조 |
| 관리자 3종 | `/admin/dashboard` · `/users` · `/styles` | 데모 범위 밖. **작품 검수는 열렸다** |

> **로그인 화면은 실제로 동작한다.** 막힌 `/auth/login` 은 ID/PW 양식 쪽이고,
> OAuth 는 `request()` 가 아니라 `window.location.assign(`${API_BASE}/auth/{provider}/login`)`
> 으로 브라우저를 직접 보낸다(`features/account/api/auth.ts:56`). 그래서 이 대조표에는
> 안 잡히지만 실제로는 통한다.

### 7.5 규칙은 지켜지고 있는 것

- 외부 업무 API는 모두 `/api` prefix이고 `/api/v1`을 쓰지 않는다.
- 성공 envelope `{data}`와 오류 최상위 `{code, message, traceId, fields, details}`가 코드·문서·FE 클라이언트에서 일치한다.
- 목록 API는 cursor pagination(`items/nextCursor/hasNext/total`)을 쓴다.
- 상태 변경은 `/publish`, `/upload-complete`처럼 행동 endpoint를 쓴다.
- nginx는 `/api`, `/dev`, 정적 자원만 연다. `/chain`과 ML 경로는 외부에 없다.

---

## 8. 갱신 규칙

- API 경로나 상태가 바뀌면 **`02_Backend/docs/api-specification.md`와 이 문서를 함께** 고친다.
- ML 경로가 바뀌면 이 문서 §4가 정본이므로 여기를 먼저 고치고 `05_ML/README.md`를 맞춘다.
- 큐 계약이 바뀌면 `05_ML/worker/README.md`가 정본이다. 여기(§5)는 요약이므로 그다음에 맞춘다.
- §7의 항목이 닫히면 표에서 지우고, 닫힌 근거(커밋·MR)를 남긴다.
- **§7.3은 손으로 세지 않는다.** `check-contracts.sh` ⑥이 매 빌드마다 대조하고,
  백엔드가 새로 만들면 `api-contract-baseline.txt`에서 지우라고 알려준다.
  그 목록이 사실이고 이 문서는 그 요약이다.
