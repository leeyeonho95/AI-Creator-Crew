# AICC 통합 API 명세서

작성 기준일: 2026-09-18 · 대상 브랜치: `dev`

프로젝트 전체의 HTTP 경계를 한 곳에 모은 문서다. **Backend(Spring Boot)** 와
**ML(FastAPI)** 를 다루며, Node listener 계약은 [Chain API 명세 v2](../03_Chain/docs/Chain_API_명세_v2.md)
를 참조로 연결만 한다.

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
                                                          ├──> ML (FastAPI) :8000   [미배선]
                                                          └──> chain-listener :3000 /ops/*
                                      chain-listener ──> Spring /internal/chain/confirmed  [미구현]
```

- 외부에 열린 포트는 22 / 80 / 443뿐이다. ML과 listener는 컨테이너 네트워크 전용이다.
- nginx에 `/chain` location은 없다. 브라우저는 listener에 도달할 수 없다.
- **FE는 ML을 직접 부르지 않는다.** 반드시 Spring을 거친다.

| 서비스 | 내부 주소 | 외부 prefix | 인증 |
| --- | --- | --- | --- |
| Backend | `http://backend:8080` | `/api` | JWT HttpOnly Cookie + CSRF |
| ML | `http://ml:8000` | 없음 | `X-Internal-Key` header |
| chain-listener | `http://chain-listener:3000` | 없음 | `X-Internal-Api-Key` header |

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
| 구현 | PATCH | `/api/users/me` | USER + CSRF | 닉네임 2~12자 수정 |
| 구현 | PATCH | `/api/users/me/wallet` | USER + CSRF | 최초 1회 지갑 연결, `204` |
| 예정 | POST | `/api/auth/signup` · `/api/auth/login` | 공개 + CSRF | ID/PW 인증 도입 자체가 미확정 |
| 예정 | GET | `/api/auth/check-id?value=` | 공개 | 〃 |

OAuth 성공/실패 redirect query는 `?result=success&provider=` / `?result=failure&provider=&reason=`이며
code·provider token·AICC JWT를 절대 싣지 않는다.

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
| 구현 | POST | `/api/works/{workId}/upload-complete` | 소유자 + CSRF | 검증 후 `ANALYSIS_PENDING` 전이와 AI Job 생성. 멱등 |
| 예정 | GET | `/api/users/me/works` | USER | 내 작품과 분석 상태 |
| 예정 | POST | `/api/users/me/works/{workId}/hidden` | 소유자 + CSRF | `{isHidden}` |
| 예정 | GET | `/api/works/{workId}/prompt` | 소유자/열람권 | 비공개 prompt 원문 |
| 구현 | GET | `/api/works/{workId}/analysis` | 소유자 | 최신 AI 분석 job 상태, 적용 태그, 재시도 가능 여부 |
| 구현 | POST | `/api/works/{workId}/analysis/retry` | 소유자 + CSRF | 최종 실패 Job에 새 revision 생성. `202` 반환 |

업로드는 3단계다. `POST /api/works` → 브라우저가 Presigned URL로 직접 `PUT` →
`POST /api/works/{workId}/upload-complete`. 서버에 multipart를 보내지 않는다.
허용은 PNG/JPEG/WebP, 최대 10MB, 짧은 변 1024px 이상이다.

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

### 3.5 아직 Controller가 없는 나머지

| 영역 | 대표 경로 | 비고 |
| --- | --- | --- |
| AI Studio | `/api/studio/models`, `/generate`, `/jobs/{id}`, `/upload`, `/creations`, `/works/{id}/classification`, `/works/{id}/submit` | ML 연동 선행 |
| 토큰·구매 | `/api/tokens/balance`, `/api/tokens/transactions`, `/api/works/{id}/prompt-purchases` | 잔액 경로 미확정 — §6 |
| 멘토링 | `/api/mentoring/questions`, `/{id}/answers`, `/{id}/adoption` | FE는 `/api/mentorings` 사용 중 — §6 |
| 검증 | `/api/ranking-snapshots/{id}/verification`, `/api/votes/{id}/proof`, `/api/chain/sign-payload`, `/api/chain/relay` | |
| 관리자 | `/api/admin/topics`, `/{id}/publish` | FE는 5종 더 사용 중 — §6 |
| Topic | `/api/topics/**` | 2026-09-14 결정으로 보류 |

### 3.6 로컬 전용 화면

| Path | 용도 |
| --- | --- |
| `GET /dev/auth-test` | 로그인·닉네임·작품 업로드 수동 검증 |
| `GET /dev/blockchain-test` | MetaMask 지갑 연결, 가입 보상과 실제 작품 provenance 조회 |
| `GET /dev/play-test` | 실제 `/api/play/**` 투표→완료→보상 파이프라인 |

운영 profile에는 경로 자체가 등록되지 않는다.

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

> 태깅 라우터에는 prefix가 없고 코칭만 `/coach`를 쓴다. 명명이 갈린다 — §6 참조.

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

## 5. Node listener 계약 (참조)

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
| POST | `/internal/chain/confirmed` | **listener → Spring** | **미구현** — §6 |

`/chain/read/*`는 2026-09-11 결정으로 폐쇄됐다. nginx에 `/chain` location이 없어
외부에서는 도달할 수 없다. 상세는 [Chain API 명세 v2](../03_Chain/docs/Chain_API_명세_v2.md).

---

## 6. 명세 불일치 현황 (2026-09-18 점검)

중간 점검에서 확인한 항목이다. **문서만 고쳐서는 닫히지 않는 것**을 위에 둔다.

### 6.1 서비스 간 계약이 실제로 끊긴 곳

| # | 내용 | 근거 |
| --- | --- | --- |
| 1 | listener가 `POST /internal/chain/confirmed`를 호출하지만 Spring에 Controller가 없고 `/internal/**`은 `denyAll()`이다. 시즌·체크포인트 봉인 확정 알림이 전부 실패한다 | `03_Chain/listener/src/confirmWatcher.js:22`, `02_Backend/app/.../SecurityConfig.java:72` |
| 2 | Spring이 ML을 전혀 호출하지 않는다. compose가 `ML_BASE_URL`을 넘기지만 읽는 코드가 없다 | `06_Infra/docker-compose.yml:177` |
| 3 | ML README가 요구한 설정 키는 `AI_BASE_URL`인데 compose가 주는 이름은 `ML_BASE_URL`이다. 배선하기 전에 이름을 먼저 맞춰야 한다 | `05_ML/README.md §6`, `06_Infra/docker-compose.yml:177` |
| 4 | listener가 `/chain/read`를 여전히 mount한다. 폐쇄 결정과 코드가 어긋난다. nginx가 막고 있어 외부 영향은 없지만 코드가 결정을 반영하지 않았다 | `03_Chain/listener/src/index.js:38` |

### 6.2 문서 간 불일치

| # | 내용 |
| --- | --- |
| 5 | `integration-design.md`의 AI 계약은 비동기 job(`POST /internal/v1/tagging-jobs`, `GET .../{jobId}`)인데 실제 ML은 동기 `POST /analyze` 하나다. 같은 문서가 "FastAPI 코드는 현재 체크아웃에 없다"고 적고 있으나 `05_ML/`은 존재한다 |
| 6 | 잔액 조회 경로가 둘이다. Chain 문서는 `GET /api/me/balance`, Backend 명세 §4.7은 `GET /api/tokens/balance`다 |
| 7 | 내부 API 키 header 이름이 서비스마다 다르다. ML은 `X-Internal-Key`, listener는 `X-Internal-Api-Key`인데 **값은 같은 `INTERNAL_KEY`** 를 쓴다 |
| 8 | `docs/기능목록.md`가 링크한 `docs/functional-spec.md`가 없다 |

### 6.3 FE 호출 경로와 BE 계약의 차이

FE는 MSW mock으로 동작 중이라 화면은 정상으로 보인다. **실 서버를 붙이는 순간 404가 된다.**

| FE가 부르는 경로 | BE 계약 | 판정 |
| --- | --- | --- |
| `/me/profile`, `/me/settings`, `/me/wallet`, `/me/profile-image` | `/api/users/me**` | FE 수정. FE 안에서도 `/users/me/wallet`과 `/me/wallet`을 **둘 다** 쓴다 |
| `/game/{kind}/start`, `/{id}/quiz`, `/{id}/answer` | `/api/games/sets`, `/answers`, `/finish` | 경로 확정 필요 |
| `/mentorings`, `/mentors`, `/mentorings/{id}/respond` 외 | `/api/mentoring/questions` 계열 | 경로 확정 필요 |
| `/verify/seasons`, `/verify/{slug}/{no}/log` | `/api/seasons`, `/api/ranking-snapshots/{id}/verification` | 경로 확정 필요 |
| `/rankings/monthly/works`, `/rankings/monthly/creators` | 명세에 없음 | 월간 랭킹 범위 결정 필요 |
| `/users/{handle}`, `/users/me/works/{id}/report` | 명세에 없음 | 〃 |
| `/studio/jobs/{id}/settle` | 명세에 없음 (`/studio/**` 나머지는 일치) | 〃 |
| `/admin/dashboard`, `/admin/works`, `/admin/users`, `/admin/styles`, `/admin/style-appeals` | `/api/admin/topics`만 예정 | 관리자 범위 결정 필요 |
| `/auth/signup`, `/auth/login`, `/auth/check-id` | §4.1 예정과 일치 | 도입 여부 결정 필요 |

이미 일치하는 것: `/styles`, `/tags/suggest`, `/works`, `/works/{id}`, `/users/me`,
`/users/me/wallet`, `/users/me/works`, `/users/me/works/{id}/hidden`, `/play/**`,
`/rankings/{works,creators,me}`.

### 6.4 규칙은 지켜지고 있는 것

- 외부 업무 API는 모두 `/api` prefix이고 `/api/v1`을 쓰지 않는다.
- 성공 envelope `{data}`와 오류 최상위 `{code, message, traceId, fields, details}`가 코드·문서·FE 클라이언트에서 일치한다.
- 목록 API는 cursor pagination(`items/nextCursor/hasNext/total`)을 쓴다.
- 상태 변경은 `/publish`, `/upload-complete`처럼 행동 endpoint를 쓴다.
- nginx는 `/api`, `/dev`, 정적 자원만 연다. `/chain`과 ML 경로는 외부에 없다.

---

## 7. 갱신 규칙

- API 경로나 상태가 바뀌면 **`02_Backend/docs/api-specification.md`와 이 문서를 함께** 고친다.
- ML 경로가 바뀌면 이 문서 §4가 정본이므로 여기를 먼저 고치고 `05_ML/README.md`를 맞춘다.
- §6의 항목이 닫히면 표에서 지우고, 닫힌 근거(커밋·MR)를 남긴다.
