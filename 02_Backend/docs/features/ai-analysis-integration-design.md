# 작품 AI 분석 연동 설계

- 상태: Draft
- 관련 Jira: `S15P21A302-178`(FastAPI 자동 태깅), Backend 연동 Story는 별도 연결 필요
- 브랜치: `feat/BE/ai-analysis-integration`
- 담당: 서동호
- 최종 수정일: 2026-09-18
- 외부 계약 기준: FastAPI 담당자가 전달한 `tagging-api.md`, schema version `0.2`

## 1. 목적

기존 작품 업로드 API를 유지하면서 업로드 완료 뒤 FastAPI의 태깅·유해성 분석을 비동기 후속 작업으로 연결한다.

```text
사용자 업로드 완료
  -> Spring이 이미지 자체를 검증
  -> AI 분석 Job을 PostgreSQL에 저장
  -> 사용자 요청은 즉시 종료
  -> Spring Worker가 FastAPI /analyze 호출
  -> AI 원본 결과와 서비스 적용 결과 저장
  -> 공개 허용 / 관리자 검토 / 차단 상태 결정
```

이 브랜치의 결과는 `feat/BE/work-registry`의 선행 조건이다. WorkRegistry는 AI 분석과 moderation을 통과해 `ACTIVE`가 된 작품만 온체인에 등록한다.

## 2. 핵심 결정

| 항목 | 결정 |
|---|---|
| 기존 업로드 API | 유지한다. `/api/works`, `/api/works/{workId}/upload-complete`를 갈아엎지 않는다. |
| 사용자 요청 | FastAPI 결과를 기다리지 않는다. Job 저장 후 즉시 응답한다. |
| FastAPI API | 실제 구현인 동기 `POST /analyze`를 사용한다. |
| 비동기 경계 | Spring의 Job/Worker가 만든다. FastAPI에 비동기 Job API 추가를 요구하지 않는다. |
| Job 정본 | PostgreSQL `ai_analysis_jobs`다. |
| Worker | 기존 Spring Boot 인스턴스 내부의 `@Scheduled` Worker로 시작한다. |
| Kafka | 현재 저장소와 Compose에 없으므로 이번 브랜치에 도입하지 않는다. 도입 후에는 Job 전달부만 교체한다. |
| FastAPI의 DB 접근 | 허용하지 않는다. 결과 저장과 재시도는 Spring 책임이다. |
| moderation 실패 | 공개하지 않고 `REVIEW_NEEDED`로 보낸다. |
| 태깅 실패 | moderation이 통과하면 사용자 선언 Style을 fallback으로 사용해 공개할 수 있다. |
| mock 결과 | local에서만 허용한다. 운영에서는 공개 승인 근거로 사용하지 않는다. |
| WorkRegistry | 이 브랜치 범위가 아니다. AI 분석 완료 뒤 별도 브랜치에서 연결한다. |

## 3. 현재 구조와 변경점

### 3.1 현재 업로드 흐름

```text
POST /api/works
  -> UPLOAD_PENDING 작품·Prompt·사용자 Tag 저장
  -> MinIO PUT presigned URL 반환

Frontend -> MinIO PUT

POST /api/works/{workId}/upload-complete
  -> MinIO 객체 읽기
  -> 선언한 크기·Content-Type 대조
  -> 이미지 형식·크기·해상도·SHA-256 확인
  -> 같은 사용자의 동일 파일 중복 검사
  -> 작품을 바로 ACTIVE로 변경
```

현재 `ACTIVE`는 “업로드 완료”와 “공개 가능”을 동시에 뜻한다. AI 분석을 연결하면 두 의미를 분리해야 한다.

### 3.2 변경 후 흐름

```text
UPLOAD_PENDING
  -> upload-complete
  -> ANALYSIS_PENDING + ai_analysis_jobs.QUEUED
  -> Worker가 Job 선점
  -> FastAPI /analyze
  -> 결과 저장
     - moderation allow  -> ACTIVE
     - moderation review -> REVIEW_NEEDED
     - moderation block  -> REJECTED
     - 영구 연동 실패    -> ANALYSIS_PENDING 유지 + Job FAILED
```

기존 `ACTIVE` 작품은 migration으로 되돌리지 않는다. 신규 업로드와 명시적으로 재분석한 작품부터 새 파이프라인을 적용한다.

## 4. 범위

### 4.1 포함 범위

- Artwork 분석 대기·검토·차단 상태 추가
- `ai_analysis_jobs`와 AI 원본 Tag 저장 구조
- 기존 업로드 완료 트랜잭션에서 최초 Job 원자적 생성
- FastAPI `/analyze`, `/vocabulary`, `/health` Client
- `X-Internal-Key` 서비스 인증
- ML 전용 내부 키 설정과 기존 `INTERNAL_KEY` 호환 전환
- PostgreSQL 기반 Job 선점·lease·재시도
- FastAPI 응답의 스키마·Tag·moderation 검증
- AI 원본 결과와 현재 서비스 적용 Tag 분리
- STYLE·SUBJECT·MOOD vocabulary 저장
- free tag 원본 보존
- 작품 상태와 대표 Style 원자적 반영
- 작품 소유자용 분석 상태 조회 API
- 실패 Job 수동 재시도 API
- Swagger와 PostgreSQL을 이용한 수동 검증 방법
- API·ERD·migration·환경 변수 문서 갱신

### 4.2 제외 범위

- FastAPI 모델·endpoint 구현 변경
- Kafka 신규 도입과 별도 Worker 인스턴스 배포
- ~~관리자 moderation 검토 화면과 승인·반려 API~~ → **2026-09-21 구현됨.** 21.2 참조
- 사용자 Tag 편집 UI
- 재태깅 운영 화면과 전체 과거 작품 일괄 재분석
- AI Studio 이미지 생성
- WorkRegistry 온체인 등록
- 이미지 embedding 검색
- 자동 테스트 신규 작성

~~관리자 검토 기능이 구현되기 전 `REVIEW_NEEDED` 작품은 공개되지 않으며 관리자가 DB를 직접 바꿔 통과시키는 방식을 운영 기능으로 간주하지 않는다.~~

**2026-09-21 정정.** `GET /api/admin/works`·`POST /api/admin/works/{workId}/decide`가 구현됐다. DB를 손으로 고칠 필요가 없다 — 21.2 참조.

## 5. FastAPI 계약

### 5.1 분석 요청

```http
POST ${ML_BASE_URL}/analyze
X-Internal-Key: ${ML_INTERNAL_KEY}
Content-Type: multipart/form-data
```

Spring이 사용하는 form field:

| 이름 | 값 |
|---|---|
| `image_url` | 외부 GPU 서버에서도 접근 가능한 짧은 TTL의 MinIO public presigned GET URL |
| `artwork_id` | Backend `artworks.id` 문자열 |

`file` 전송은 테스트용 계약이므로 운영 Client에서는 사용하지 않는다. 원본 Prompt와 사용자 정보도 FastAPI에 보내지 않는다. `http://minio:9000` 같은 Docker 내부 주소는 외부 AI 서버에서 접근할 수 없으므로 `aicc.storage.public-endpoint`를 사용하는 기존 `ArtworkImageUrlResolver`의 URL을 전달한다.

### 5.2 응답 처리

필수 상위 필드:

```json
{
  "schema_version": "0.2",
  "artwork_id": "123",
  "tags": {
    "style": [],
    "subject": [],
    "mood": []
  },
  "tagging": {"status": "ok", "error": null},
  "moderation": {
    "status": "ok",
    "decision": "allow",
    "scores": {},
    "flags": []
  },
  "model": {"tagger": "...", "moderator": "..."},
  "free_tags": [],
  "free_parent": null,
  "free_tags_en": [],
  "elapsed_ms": 100,
  "mock": false
}
```

DTO 정책:

- FastAPI는 호환 가능한 필드를 예고 없이 추가할 수 있으므로 각 외부 DTO에 `@JsonIgnoreProperties(ignoreUnknown = true)`를 적용한다.
- 애플리케이션 전체 ObjectMapper의 unknown field 정책은 바꾸지 않는다. 다른 외부 계약의 오류까지 숨길 수 있기 때문이다.
- `schema_version`은 지원 목록과 대조한다. 이번 구현은 `0.2`만 지원한다.
- 응답 `artwork_id`는 요청 값과 반드시 같아야 한다.
- `tags.style`, `tags.subject`, `tags.mood` key는 모두 존재해야 한다.
- schema `0.2`에서는 style 1개, subject 상위 최대 2개·하위 최대 2개, mood 최대 2개, 자유 태그 최대 7개를 확인한다. 하위 subject의 parent는 같은 응답의 상위 subject에 있어야 한다.
- `tagging.failed`의 닫힌 태그는 비어 있어야 하고, `moderation.failed`는 `review`와 빈 scores·flags를 반환해야 한다.
- confidence는 `0 <= value <= 1`이어야 한다.
- unknown axis, unknown code, 중복 code, 잘못된 parent 관계는 결과 적용을 중단하는 계약 오류다.
- `moderation.decision`은 `allow`, `review`, `block` 중 하나여야 한다.
- HTTP 200이어도 `tagging.status`와 `moderation.status`를 각각 판정한다.
- 원본 응답 JSON은 향후 필드 추가와 모델 감사에 대비해 JSONB로 보존한다.
- `free_tags_en`은 번역 문제를 진단하기 위한 값이다. DTO에서는 수신하지만 정규화 테이블에는 저장하지 않고 원본 응답 JSON에만 남긴다.

### 5.3 Vocabulary

```http
GET ${ML_BASE_URL}/vocabulary
```

FastAPI가 닫힌 어휘의 정본이다. Spring은 응답을 별도 동기화 서비스로 DB에 반영한다.

정책:

- 새 code는 추가한다.
- 기존 code는 정렬 순서·활성 상태·taxonomy version만 갱신한다. 표시 이름·소속 축·parent가 바뀌면 동기화를 중단하고 전체 트랜잭션을 롤백한다. 의미 변경이 필요하면 별도 migration에서 검토한다.
- 응답에서 사라진 code는 삭제하거나 재사용하지 않고 `active=false`로 전환한다.
- 이미 작품·경기에서 사용된 Tag FK는 보존한다.
- `/vocabulary` 장애가 애플리케이션 시작 자체를 막지 않게 한다.
- 분석 응답을 적용할 때 사용한 taxonomy version을 Job에 저장한다.
- 관리자는 `POST /api/admin/ai/vocabulary/sync`로 명시적으로 동기화할 수 있다.
- `AI_VOCABULARY_SYNC_ENABLED=true`일 때 초기 지연 후 주기 동기화를 실행한다. 현재 기본값은 `true`다.
- FastAPI 호출은 DB 트랜잭션 밖에서 수행하고, 검증을 모두 통과한 vocabulary만 하나의 트랜잭션으로 반영한다.

현재 DB의 `style-7`, `style-8`처럼 FastAPI vocabulary에서 빠진 code가 있으면 비활성화하되, 과거 작품과 Evaluation 기록은 유지한다. 픽셀 아트의 정식 code는 `style-9`이며 `pixel-art`를 새 정식 code로 사용하지 않는다.

### 5.4 Health

`GET /health`의 `ok`와 `loaded`는 운영 상태 표시용이다. `loaded=false`는 첫 분석 요청이 모델 로딩 때문에 오래 걸릴 수 있다는 뜻이지, 곧바로 서비스 장애라는 뜻은 아니다.

Worker는 매 Job 전 health를 호출하지 않는다. 모니터링 또는 local 검증 화면에서만 사용한다.

## 6. 내부 인증과 설정

목표 설정:

```yaml
aicc:
  ai:
    enabled: ${AI_ANALYSIS_ENABLED:false}
    base-url: ${ML_BASE_URL:http://ml:8000}
    internal-key: ${ML_INTERNAL_KEY:${INTERNAL_KEY:}}
    connect-timeout: ${ML_CONNECT_TIMEOUT:2s}
    read-timeout: ${ML_READ_TIMEOUT:30s}
    allow-mock-results: ${ML_ALLOW_MOCK_RESULTS:false}
    worker:
      enabled: ${AI_ANALYSIS_WORKER_ENABLED:true}
      fixed-delay: ${AI_ANALYSIS_WORKER_DELAY:5s}
      batch-size: ${AI_ANALYSIS_WORKER_BATCH_SIZE:5}
      lease-duration: ${AI_ANALYSIS_LEASE_DURATION:1m}
      max-attempts: ${AI_ANALYSIS_MAX_ATTEMPTS:5}
```

키 정책:

- 목표는 `ML_INTERNAL_KEY`와 `CHAIN_INTERNAL_KEY`를 분리하는 것이다.
- 전환기에는 기존 Compose의 `INTERNAL_KEY`를 fallback으로 허용한다.
- FastAPI에는 기존 변수명 `INTERNAL_KEY`로 `ML_INTERNAL_KEY` 값을 주입해도 된다.
- 내부 키, presigned URL, Prompt 원문은 로그에 남기지 않는다.
- `enabled=true`인데 key나 base URL이 비어 있으면 시작 시 설정 오류를 발생시킨다.
- local mock 연동에서만 `allow-mock-results=true`를 허용한다.

## 7. 비동기 처리와 Worker

### 7.1 사용자 요청과 FastAPI 호출 분리

FastAPI `/analyze`는 동기 API지만, 사용자 요청은 비동기로 끝낸다.

```text
Frontend          Spring API          PostgreSQL          Spring Worker        FastAPI
   |                  |                    |                    |                  |
   | upload-complete  |                    |                    |                  |
   |----------------->|                    |                    |                  |
   |                  | Artwork+Job commit |                    |                  |
   |                  |------------------->|                    |                  |
   |<-----------------| ANALYSIS_PENDING   |                    |                  |
   |                  |                    |                    |                  |
   |                  |                    |<-- QUEUED 선점 -----|                  |
   |                  |                    |                    |-- /analyze ----->|
   |                  |                    |                    |<-- result --------|
   |                  |                    |<-- 결과 commit -----|                  |
```

### 7.2 Worker 구현

이번 브랜치는 기존 Spring Boot 안에 `@Scheduled` Worker를 둔다. 별도 EC2나 별도 컨테이너를 만들지 않는다.

처리 순서:

1. 실행 가능한 `QUEUED` 또는 `RETRY_WAIT` Job ID를 batch 조회한다.
2. 조건부 UPDATE 또는 `FOR UPDATE SKIP LOCKED`로 하나를 선점한다.
3. 상태를 `RUNNING`, `lease_until`, `attempt_count`와 함께 commit한다.
4. DB 트랜잭션 밖에서 새로운 MinIO presigned GET URL을 발급한다.
5. DB 트랜잭션 밖에서 FastAPI를 호출한다.
6. 새 트랜잭션에서 응답과 작품 상태를 저장한다.
7. 프로세스 중단으로 lease가 만료된 `RUNNING` Job은 다음 실행에서 회수한다.

다중 Backend 인스턴스가 동시에 실행돼도 하나의 Job을 한 Worker만 선점해야 한다.

### 7.3 Kafka 확장

현재 Backend Gradle과 `06_Infra/docker-compose.yml`에는 Kafka가 없다. 따라서 이번 브랜치에서 Kafka 의존성·broker·topic을 임의로 추가하지 않는다.

Kafka가 실제 도입되면 다음 부분만 교체한다.

```text
현재: @Scheduled -> DB에서 실행 가능한 Job 탐색
향후: @KafkaListener -> message의 jobId로 DB Job 선점
```

Kafka 메시지는 알림이고 PostgreSQL Job이 정본이다. Kafka를 도입해도 Job 상태, unique constraint, 결과 저장 구조는 유지한다.

## 8. 상태 모델

### 8.1 Artwork 상태

```text
UPLOAD_PENDING
    |
    | upload-complete + 최초 Job 생성
    v
ANALYSIS_PENDING
    |\
    | +-- moderation allow ----------------> ACTIVE
    | +-- moderation review/failed --------> REVIEW_NEEDED
    | +-- moderation block ----------------> REJECTED
    |
    +-- 모든 재시도 소진 ---------------> ANALYSIS_PENDING
                                         (Job FAILED, 소유자 재시도 가능)
```

`RUNNING`은 Job 상태로만 표현하고 Artwork에 중복 저장하지 않는다.

`ACTIVE`가 된 뒤 재분석을 요청하는 기능은 이번 브랜치의 자동 흐름에 포함하지 않는다. 후속 재태깅에서는 기존 공개 상태를 유지할지 다시 비공개로 돌릴지 별도 정책이 필요하다.

### 8.2 Job 상태

```text
QUEUED
  -> RUNNING
     -> SUCCEEDED
     -> RETRY_WAIT
     -> FAILED

RETRY_WAIT -> RUNNING
FAILED -> QUEUED  // 명시적인 소유자 재시도 시 새 revision 생성 권장
```

유효한 HTTP 200 응답을 저장했다면 component status가 실패여도 Job 자체는 `SUCCEEDED`다.

- `tagging.failed`: 분석 응답은 완료됐지만 Tag 결과가 없음
- `moderation.failed`: 분석 응답은 완료됐지만 공개 판정은 `REVIEW_NEEDED`

외부 연동 자체가 실패하거나 응답 계약이 깨졌을 때만 `RETRY_WAIT` 또는 `FAILED`를 사용한다.

## 9. 결과 적용 정책

| FastAPI 결과 | Artwork | Tag 적용 |
|---|---|---|
| moderation `ok/allow`, tagging `ok` | `ACTIVE` | AI STYLE·SUBJECT·MOOD 적용 |
| moderation `ok/allow`, tagging `failed` | `ACTIVE` | 사용자 선언 STYLE 유지, AI Tag 없음 |
| moderation `ok/review` | `REVIEW_NEEDED` | AI 원본 결과는 저장, 공개 적용은 보류 |
| moderation `ok/block` | `REJECTED` | AI 원본 결과는 저장, 공개 적용 안 함 |
| moderation `failed/review` | `REVIEW_NEEDED` | AI 원본 결과는 저장, 공개 적용 안 함 |
| `mock=true`, 운영 | `REVIEW_NEEDED` | 운영 승인 근거로 사용하지 않음 |

moderation score와 flags는 사용자 API에 노출하지 않는다. 관리자 검토 API가 생길 때 권한이 있는 응답에만 포함한다.

## 10. Style과 Tag 정책

### 10.1 현재 충돌

현재 업로드 요청은 사용자가 `primaryStyleId`를 필수로 선택하고, 대표 STYLE Tag를 즉시 `source=USER`, `primary_style=true`로 저장한다.

FastAPI 계약은 다음을 요구한다.

- AI STYLE은 정확히 하나다.
- STYLE은 Evaluation 매칭 기준이다.
- 사용자가 STYLE을 수정할 수 없다.

기존 `primary_style_override_count`의 “사용자 1회 수정” 정책과도 충돌한다.

### 10.2 이번 브랜치 적용안

- 기존 API 호환을 위해 `primaryStyleId` 입력은 제거하지 않는다.
- 사용자 입력은 `declared_style_tag_id`로 별도 보존한다.
- 업로드 준비 시 기존처럼 임시 대표 STYLE을 둘 수 있지만 작품은 공개되지 않는다.
- tagging 성공 시 AI STYLE이 최종 `primary_style=true`, `source=AI`가 된다.
- 기존 사용자 대표 STYLE 링크는 제거하되 선언값은 `declared_style_tag_id`에 남긴다.
- tagging 실패 + moderation allow일 때만 선언 STYLE을 fallback 대표 STYLE로 유지한다.
- fallback 작품은 후속 재태깅 대상임을 Job component status로 식별한다.

WorkRegistry는 최종 대표 STYLE과 그 source를 확인한다. 제품 정책이 “AI STYLE 외 등록 금지”로 바뀌면 fallback 작품은 `ACTIVE` 대신 분석 대기로 유지하도록 후속 조정한다.

### 10.3 닫힌 Tag와 자유 Tag

- `style`, `subject`, `mood`는 `tags`와 `artwork_tags`를 재사용한다.
- `TagCategory`는 `STYLE`, `SUBJECT`, `MOOD`, `HASHTAG`으로 확장한다.
- hierarchy는 `tags.parent_id`로 표현한다.
- AI 응답 원본은 Job별 별도 행에 저장해 사용자가 결과를 편집해도 보존한다.
- `free_tags`는 닫힌 어휘가 아니므로 `tags`에 자동 삽입하지 않는다.
- 이번 브랜치에서는 원본 응답 JSONB에 보존하고 검색 인덱스·승격 통계용 정규화는 후속으로 둔다.

## 11. 데이터베이스 설계

구현 시작 당시에는 최신 migration이 V9여서 AI 분석 migration을 V10으로 작성했다. 이후 `dev`에 `V10__update_style_catalog_to_seven_styles.sql`이 먼저 병합됐으므로, 2026-09-18 병합 충돌 해결 과정에서 AI 분석 migration을 `V11__create_ai_analysis_jobs.sql`로 재배정했다. 수정된 FastAPI 명세에서 픽셀 아트 code가 `style-9`로 확정되어, V10이 넣은 `pixel-art`를 고치기 위한 `V12__align_pixel_art_style_code.sql`을 forward migration으로 추가했다. 이미 `dev`와 공유 DB에 반영된 migration은 수정하지 않는다.

### 11.1 artworks 변경

```text
status CHECK 확장:
  UPLOAD_PENDING
  ANALYSIS_PENDING
  ACTIVE
  REVIEW_NEEDED
  REJECTED
  UPLOAD_EXPIRED
  WITHDRAWN

declared_style_tag_id bigint nullable FK -> tags.id
```

기존 작품의 선언 Style은 현재 `artwork_tags.primary_style=true`인 Tag로 backfill할 수 있다. 새 컬럼의 NOT NULL 여부는 기존 데이터 backfill 결과를 확인한 뒤 결정한다.

공개 Gallery와 Evaluation 후보 조건은 계속 `status='ACTIVE' AND hidden=false`이므로 분석 대기·검토·차단 작품은 자동 제외된다.

### 11.2 ai_analysis_jobs

```text
id                  bigint PK
artwork_id          bigint FK NOT NULL
revision            integer NOT NULL
request_id          uuid UNIQUE NOT NULL
status              varchar NOT NULL
schema_version      varchar
taxonomy_version    varchar
tagging_status      varchar
tagging_error       varchar
moderation_status   varchar
moderation_decision varchar
tagger_model        varchar
moderator_model     varchar
mock_result         boolean
elapsed_ms          integer
response_payload    jsonb
attempt_count       integer NOT NULL DEFAULT 0
next_retry_at       timestamptz
lease_until         timestamptz
error_code          varchar
error_message       varchar
created_at          timestamptz NOT NULL
started_at          timestamptz
completed_at        timestamptz
updated_at          timestamptz NOT NULL
version             bigint NOT NULL DEFAULT 0
```

제약과 인덱스:

- `UNIQUE (artwork_id, revision)`
- `revision > 0`
- `attempt_count >= 0`
- 상태별 완료 시각·lease CHECK
- `(status, next_retry_at, lease_until)` Worker 조회 인덱스
- `response_payload`는 유효 응답을 받기 전까지 NULL

### 11.3 ai_analysis_job_tags

AI 원본 결과를 보존한다.

```text
analysis_job_id bigint FK
tag_id          bigint FK
axis            varchar
parent_tag_id   bigint nullable FK
confidence      numeric(5,4)
created_at      timestamptz

PRIMARY KEY (analysis_job_id, tag_id)
```

`artwork_tags`는 현재 서비스에 적용된 Tag, `ai_analysis_job_tags`는 특정 모델·revision이 낸 원본 결과다.

### 11.4 tags 변경

```text
category         STYLE | SUBJECT | MOOD | HASHTAG
parent_id        nullable FK -> tags.id
taxonomy_version nullable varchar
active           기존 필드 재사용
```

- STYLE과 MOOD는 parent를 가질 수 없다.
- SUBJECT sub tag의 parent는 SUBJECT여야 한다.
- 기존 HASHTAG에는 taxonomy version과 parent를 강제하지 않는다.
- 삭제된 vocabulary code는 행을 삭제하지 않고 active=false로 변경한다.

## 12. 업로드 완료 트랜잭션

`ArtworkUploadService.complete`의 책임을 다음처럼 변경한다.

1. 작품 소유권과 현재 상태를 확인한다.
2. MinIO 객체와 이미지 bytes를 검증한다.
3. 기존 SHA-256 중복 검사를 수행한다.
4. 이미지 메타데이터를 저장한다.
5. 작품을 `ANALYSIS_PENDING`으로 전환한다.
6. `(artworkId, revision=1)` Job을 원자적으로 insert한다.
7. commit 후 `ANALYSIS_PENDING` 응답을 반환한다.

FastAPI HTTP 호출과 presigned GET URL 발급은 이 트랜잭션 안에서 하지 않는다.

같은 `upload-complete` 요청이 재전송되면:

- 작품이 `ANALYSIS_PENDING`, `ACTIVE`, `REVIEW_NEEDED`, `REJECTED`이고 revision 1 Job이 있으면 기존 결과를 반환한다.
- 두 동시 요청이 모두 Job을 만들려 해도 `UNIQUE (artwork_id, revision)`으로 한 행만 허용한다.
- 다른 오류를 unique 충돌로 오인하지 않도록 constraint 이름을 확인한다.

## 13. Client 오류와 재시도

| 결과 | 처리 |
|---|---|
| HTTP 200 + 유효 payload | 결과 저장, component status별 Artwork 전이 |
| HTTP 400 | 내부 요청 버그. 자동 재시도하지 않고 `FAILED` |
| HTTP 401 | key 설정 오류. 자동 재시도하지 않고 `FAILED` |
| HTTP 422 | 계약·요청 오류. 자동 재시도하지 않고 `FAILED` |
| HTTP 502 | MinIO 일시 장애 가능. backoff 재시도 |
| HTTP 5xx | 제한된 backoff 재시도 |
| connect timeout | 제한된 backoff 재시도 |
| read timeout | FastAPI는 외부 상태를 저장하지 않으므로 같은 revision 재시도 가능 |
| schema 불일치 | 계약 오류. 무한 재시도하지 않고 `FAILED` |

FastAPI `/analyze`는 분석 결과를 외부 저장소에 쓰지 않는 계산 API다. 따라서 timeout 뒤 재호출이 체인 전송처럼 중복 외부 상태를 만들지는 않는다. 다만 같은 Job의 attempt count와 오류 이력은 보존한다.

재시도 예시:

```text
1차 실패 -> 10초
2차 실패 -> 30초
3차 실패 -> 2분
4차 실패 -> 10분
5차 실패 -> FAILED
```

정확한 값은 설정으로 둔다.

## 14. 운영 API

### 14.1 업로드 완료

기존 경로를 유지한다.

```http
POST /api/works/{workId}/upload-complete
```

응답 예:

```json
{
  "data": {
    "workId": "123",
    "status": "ANALYSIS_PENDING",
    "mediumUrl": "https://...",
    "width": 1024,
    "height": 1024
  }
}
```

### 14.2 분석 상태 조회

```http
GET /api/works/{workId}/analysis
```

인증: 작품 소유자.

응답 예:

```json
{
  "data": {
    "workId": "123",
    "artworkStatus": "ANALYSIS_PENDING",
    "jobStatus": "RUNNING",
    "revision": 1,
    "taggingStatus": null,
    "moderationDecision": null,
    "retryable": false,
    "updatedAt": "2026-09-18T12:00:00Z"
  }
}
```

완료 응답에는 사용자에게 공개 가능한 적용 Tag만 포함한다. moderation score, flags, 내부 오류 상세, model endpoint는 반환하지 않는다.

### 14.3 수동 재시도

```http
POST /api/works/{workId}/analysis/retry
```

인증: 작품 소유자 + CSRF.

정책:

- terminal `FAILED` Job이 있을 때만 새 revision을 만든다.
- 동일 실패 Job을 `RUNNING`으로 직접 되돌리지 않는다.
- 동시에 재시도해도 `(artwork_id, revision)`과 잠금으로 하나만 생성한다.
- moderation `review`는 연동 실패가 아니므로 소유자 retry 대상으로 보지 않는다.

## 15. Presigned URL

Worker는 매 attempt마다 새로운 GET URL을 발급한다. 이전 URL은 Job payload에 저장하지 않는다.

조건:

- FastAPI가 실행되는 네트워크에서 URL host에 접근 가능해야 한다.
- URL TTL은 FastAPI read timeout과 모델 처리 시간을 포함해야 한다.
- URL 전체는 credential이므로 로그와 DB에 저장하지 않는다.
- FastAPI가 URL을 다운로드한 뒤 모델 처리 중 URL이 만료되는 것은 문제없다.
- public endpoint 기반 URL이 ML 컨테이너에서 접근되지 않으면 AI 전용 internal presigner를 추가한다.

## 16. 보안과 공개 정책

- FastAPI는 Browser에서 직접 호출하지 않는다.
- JWT와 CSRF는 사용자→Spring API에 적용한다.
- `X-Internal-Key`는 Spring→FastAPI 서비스 인증이다.
- 운영에서 빈 내부 키로 FastAPI 인증을 끄지 않는다.
- moderation score와 flags는 사용자에게 노출하지 않는다.
- moderation `failed`를 allow로 해석하지 않는다.
- `mock=true` 결과를 운영 공개 승인으로 사용하지 않는다.
- `REVIEW_NEEDED`, `REJECTED`, `ANALYSIS_PENDING` 작품은 Gallery·Evaluation 후보에서 제외한다.
- Prompt와 사용자 ID를 FastAPI에 전달하지 않는다.

## 17. 사람이 직접 확인하는 방법

### 17.0 local 목업 페이지로 실제 분석 확인

`02_Backend/.env.example`은 local 검증용으로 `AI_ANALYSIS_ENABLED=true`,
`ML_READ_TIMEOUT=90s`를 예시로 둔다. 실제 `.env`에도 값을 설정하고 Spring을
`local` 프로필로 실행한다. 운영 Compose의 `AI_ANALYSIS_ENABLED=false` 기본값은
자동으로 바꾸지 않는다. Spring의 `ML_INTERNAL_KEY`와 FastAPI의 `INTERNAL_KEY`는
같은 값을 사용한다. FastAPI의 `/health` 및 Spring에서 발급한 MinIO presigned GET
URL에 FastAPI가 접근 가능한지도 확인한다.

실제 태깅과 유해성 판정을 함께 보려면 FastAPI를 `MODEL_BACKEND=clip`,
`TAG_ENGINE=hybrid`로 실행하고, `OLLAMA_URL`에서 `VLM_MODEL`을 제공해야 한다.
Compose 기본값인 `mock + clip`은 이 검증을 대신하지 못한다. VLM 첫 로딩은
Spring의 90초 read timeout과 Worker의 2분 lease 전에 미리 워밍업한다.
긴 추론이 필요한 환경에서는 두 제한 시간을 함께 재설계해야 하며 read timeout만
늘려서는 안 된다. mock 결과를 공개 승인으로 쓰는 `ML_ALLOW_MOCK_RESULTS=true`는
실제 유해성 검사 확인용으로 설정하지 않는다.

`http://localhost:8080/dev/auth-test`에서 local 로그인 후 이미지와 현재 API가
필수로 요구하는 **임시 선언 Style**을 선택해 업로드한다. 화면은 실제
`POST /api/works` → MinIO PUT → `POST /api/works/{id}/upload-complete` →
`GET /api/works/{id}/analysis`를 호출한다. 업로드 완료의 `ANALYSIS_PENDING`은
정상이며, 화면은 최대 10분 동안 3초 간격으로 분석 상태를 조회한다.
`SUCCEEDED + ACTIVE`만 공개 상세·갤러리에서 확인한다. `REVIEW_NEEDED`와
`REJECTED`는 분석이 끝난 비공개 판정이다. `FAILED`면 DB의 `error_code`와
FastAPI 로그를 확인한 뒤 화면에서 수동 재시도한다. 조회 제한이 끝나도 Job은
취소되지 않으며 `분석 상태 다시 조회`로 확인할 수 있다.

현재 API의 필수 `primaryStyleId`는 AI 성공 시 교체되는 임시 선언값이다.
사용자 스타일을 완전히 제거하는 정책 변경은 별도 작업이며, 이 목업 검증은
그 정책이 구현됐음을 증명하지 않는다. 분석 원본·유해성 결과·AI 태그는 아래
SQL의 `ai_analysis_jobs`, `ai_analysis_job_tags`, `artwork_tags`로 확인한다.

### 17.1 선행 환경

```text
AI_ANALYSIS_ENABLED=true
AI_ANALYSIS_WORKER_ENABLED=true
ML_BASE_URL=http://ml:8000
ML_INTERNAL_KEY=<FastAPI와 같은 값>
ML_ALLOW_MOCK_RESULTS=true  # local에서만
AI_VOCABULARY_SYNC_ENABLED=false  # 수동 확인에서는 관리자 API 사용
MODEL_BACKEND=mock          # FastAPI local 검증
```

### 17.2 확인 흐름

1. FastAPI `/health`에서 `ok=true`를 확인한다.
2. ADMIN 계정으로 Swagger의 `POST /api/admin/ai/vocabulary/sync`를 호출한다.
3. 응답 count와 `tags` 테이블의 STYLE·SUBJECT·MOOD를 확인한다.
4. Swagger에서 기존 `POST /api/works`로 작품을 준비한다.
5. 반환된 URL로 MinIO PUT을 수행한다.
6. `POST /api/works/{workId}/upload-complete`를 호출한다.
7. 응답이 `ANALYSIS_PENDING`인지 확인한다.
8. `GET /api/works/{workId}/analysis`를 반복 조회한다.
9. mock 결과 처리 후 작품과 Job 상태를 확인한다.

DB 확인 예:

```sql
SELECT category, code, display_name, sort_order, parent_id, taxonomy_version, active
FROM tags
WHERE category IN ('STYLE', 'SUBJECT', 'MOOD')
ORDER BY category, parent_id NULLS FIRST, sort_order;

SELECT id, status, image_sha256_hash, declared_style_tag_id
FROM artworks
WHERE id = :artworkId;

SELECT id, artwork_id, revision, status, schema_version,
       tagging_status, moderation_status, moderation_decision,
       attempt_count, next_retry_at, lease_until, error_code
FROM ai_analysis_jobs
WHERE artwork_id = :artworkId
ORDER BY revision;

SELECT jt.axis, t.code, jt.confidence, parent.code AS parent_code
FROM ai_analysis_job_tags jt
JOIN tags t ON t.id = jt.tag_id
LEFT JOIN tags parent ON parent.id = jt.parent_tag_id
WHERE jt.analysis_job_id = :jobId;
```

FastAPI의 `_fail`, `_delay_ms`는 외부 서비스 자체 오류 시험용 query다. 운영 Client가 임의로 노출하지 않는다. 필요하면 local 설정에서만 고정 test query를 허용하고 실제 `/api/**` 업로드 흐름을 그대로 사용한다.

## 18. 구현 단위

각 단위가 끝날 때 사용자가 검토하고 직접 커밋한다.

### 단위 1 — DB 상태 모델

- migration 번호 재확인
- Artwork 상태 확장
- `declared_style_tag_id`
- `ai_analysis_jobs`, `ai_analysis_job_tags`
- Tag category·parent·taxonomy version 확장
- Entity와 ERD 반영

최소 검증: app compile 또는 local 기동으로 Flyway와 `ddl-auto=validate` 확인.

### 단위 2 — FastAPI Client와 설정

- `AiAnalysisProperties`
- `/health`, `/vocabulary`, `/analyze` Client
- multipart 요청과 외부 DTO
- unknown field, schema, HTTP 오류 처리
- ML 전용 내부 키와 `.env.example`

최소 검증: artwork module 또는 Client가 위치한 모듈 compile. 실제 mock FastAPI가 있으면 `/health` 수동 확인.

### 단위 3 — Vocabulary 동기화

- vocabulary 응답 검증
- Tag upsert·비활성 처리
- hierarchy·상한 검증
- 애플리케이션 시작과 분리된 수동/주기 동기화 진입점

최소 검증: mock `/vocabulary` 호출 전후 tags 조회.

### 단위 4 — 업로드 완료와 Job 생성

구현 완료.

- `ACTIVE` 직행 제거
- `ANALYSIS_PENDING` 전이
- 최초 revision Job 원자적 생성
- 중복 upload-complete 멱등 처리
- 응답과 API 문서 갱신

최소 검증: 실제 MinIO 업로드 후 Artwork와 Job DB 조회.

### 단위 5 — Worker와 결과 적용

- 구현됨: 조건부 UPDATE 기반 Job 선점, attempt 증가, 만료 lease 회수
- 구현됨(이번 작업, 통합 실행 미검증): Worker 주기 실행, FastAPI 호출과 결과 적용
- DB Job 선점·lease 회수
- presigned URL 발급
- FastAPI 호출과 backoff
- 원본 응답·AI Tag 저장
- moderation·tagging 조합별 Artwork 전이
- 최종 대표 Style 적용

최소 검증: mock 결과, timeout, HTTP 오류, `tagging.failed`, `moderation.failed`를 수동 확인.

### 단위 6 — 조회·재시도와 문서 마감

- 구현됨(컴파일·통합 실행 미검증): `GET /api/works/{workId}/analysis`
- 구현됨(컴파일·통합 실행 미검증): `POST /api/works/{workId}/analysis/retry`
- Swagger 수동 검증
- API 명세·Artwork README·integration 문서 정리

최소 검증: 소유권, CSRF, 중복 재시도와 DB 상태 확인.

## 19. 검증 원칙

프로젝트 작업 지침에 따라 자동 테스트를 새로 만들거나 전체 테스트 모음을 습관적으로 실행하지 않는다.

- 각 단위 구현 전 검증 목적을 사용자에게 알린다.
- 변경 모듈 compile이나 local 기동처럼 직접적인 검증만 실행한다.
- 실제 FastAPI, MinIO, PostgreSQL이 필요한 검증은 환경이 있을 때 수동으로 수행한다.
- 실행하지 못한 외부 연동은 성공했다고 추측하지 않는다.
- FastAPI `mock` 성공은 실제 CLIP·hybrid 모델 품질 검증을 의미하지 않는다.

## 20. 완료 조건

- [x] 기존 업로드 API 경로를 유지한다.
- [x] upload-complete가 FastAPI를 기다리지 않고 `ANALYSIS_PENDING`을 반환한다.
- [x] Artwork 변경과 최초 AI Job 생성이 한 DB 트랜잭션에서 처리된다.
- [ ] 다중 Worker에서도 한 Job을 한 번만 선점한다.
- [x] FastAPI 호출은 DB 트랜잭션 밖에서 수행된다.
- [x] 매 attempt마다 새 presigned URL을 사용한다.
- [x] schema version, artwork ID, axis·개수, code, confidence, parent를 검증한다(컴파일·통합 실행 미검증).
- [x] additive 응답 필드는 검증에서 무시하되, FastAPI 응답 JSON 트리를 그대로 Job payload에 보존한다.
- [x] HTTP 200 내부 component 실패를 놓치지 않는다.
- [x] moderation 실패·review·block 작품이 공개되지 않는다.
- [x] 운영에서 mock 결과가 공개 승인으로 사용되지 않는다.
- [x] AI 원본 Tag와 현재 적용 Tag를 구분해 저장한다.
- [x] 기존 Tag code를 삭제하거나 다른 의미로 재사용하지 않는다(동기화 시 이름·축·parent 불변 검사, 컴파일·통합 실행 미검증).
- [ ] Job 실패·재시작 후 복구와 수동 재시도가 가능하다.
- [ ] 분석 상태를 소유자가 운영 API로 조회할 수 있다.
- [ ] WorkRegistry 코드는 이 브랜치에 포함하지 않는다.

## 21. 미결정·후속 사항

### 21.1 Kafka 도입 시점

인프라 담당자가 Kafka broker·topic·consumer group·local 실행 방법을 실제 저장소에 추가하면 Worker 전달 방식을 재검토한다. 그전까지 아키텍처 그림만 근거로 Kafka 의존성을 추가하지 않는다.

### 21.2 관리자 검토 — 2026-09-21 구현 완료

`GET /api/admin/works?tab=pending|appeal|done`과 `POST /api/admin/works/{workId}/decide`가 `REVIEW_NEEDED`를 매듭짓는다. 기록은 `artwork_review_decisions`(V19)에 작품당 한 행으로 남고 누가·언제·왜가 들어간다. 권한은 `SecurityConfig`의 `/api/admin/**` → `hasRole("ADMIN")`을 그대로 쓴다.

**승인은 상태만 바꾸지 않는다.** 13절 표대로 `REVIEW_NEEDED`로 간 작품은 AI 태그가 `ai_analysis_job_tags`에만 있고 `artwork_tags`에는 적용되지 않은 상태다. 승인 시 그것을 옮기지 않으면 대표 화풍 Tag의 `source`가 `USER`로 남아 WorkRegistry 온체인 등록 후보에서 걸러진다(21.5). 해시태그는 사용자의 것이므로 남긴다.

`scores`는 관리자 응답에만 실린다 — 342행의 「관리자 검토 API가 생길 때 권한이 있는 응답에만 포함한다」를 그대로 따랐다. 다만 `clip` 엔진에서는 점수 자체가 오지 않아 `0`으로 내려간다. **`0`은 「안전하다」가 아니라 「판정이 없다」는 뜻이다.**

남은 것은 감사 로그 조회 화면과 이의신청이다. 이의신청 표가 없어 `tab=appeal`은 늘 빈 목록이고 `appeal` 필드는 늘 `null`이다.

### 21.3 Style 정책 확정

FastAPI 계약의 “STYLE 편집 불가”와 기존 Backend의 `primary_style_override_count` 정책이 충돌한다. 이번 설계는 AI STYLE을 최종값으로 두고 사용자 입력을 선언값으로 보존하지만, 제품 담당과 Evaluation 담당의 확인이 필요하다.

### 21.4 실제 moderation 배포

FastAPI가 `clip` 엔진이면 moderation은 항상 `failed/review`다. 자동 공개를 사용하려면 VLM 기반 `hybrid` 또는 다른 실제 moderation provider가 배포돼야 한다.

그때까지 작품을 공개하는 길은 둘이다.

| 길 | 조건 | 태그 출처 | 온체인 등록 |
| --- | --- | --- | --- |
| 관리자 검수 | `AI_ANALYSIS_ENABLED=true` | AI (승인 시 적용) | **된다** |
| AI 끄기 | `AI_ANALYSIS_ENABLED=false` | 사용자 선언(`USER`) | 안 된다 |

`false`는 ML 없이 도는 **로컬·데모용**이다. `upload-complete`가 Job을 만들자마자 `SUCCEEDED`로 닫고(`tagger_model`·`moderator_model` = `disabled`) 작품을 곧장 `ACTIVE`로 보낸다. 이 분기가 없으면 Job을 넣는 쪽만 돌고 꺼내는 쪽(`AiAnalysisWorker`)은 조건부 Bean이라 작품이 `ANALYSIS_PENDING`에 영구히 갇힌다.

### 21.5 WorkRegistry

AI 결과가 `ACTIVE`로 확정된 후 `feat/BE/work-registry`가 contentHash·metadataHash 생성과 온체인 등록을 수행한다. 이 브랜치는 온체인 요청을 만들지 않는다.

## 22. 예상 변경 파일

실제 migration 번호와 클래스명은 각 구현 단위 시작 시 확정한다.

신규 후보:

```text
02_Backend/docs/features/ai-analysis-integration-design.md
02_Backend/app/src/main/resources/db/migration/V<next>__create_ai_analysis_jobs.sql
02_Backend/modules/artwork/src/main/java/.../ai/AiAnalysisJob.java
02_Backend/modules/artwork/src/main/java/.../ai/AiAnalysisJobStatus.java
02_Backend/modules/artwork/src/main/java/.../ai/AiAnalysisClient.java
02_Backend/modules/artwork/src/main/java/.../ai/RestAiAnalysisClient.java
02_Backend/modules/artwork/src/main/java/.../ai/AiAnalysisWorker.java
02_Backend/modules/artwork/src/main/java/.../ai/AiAnalysisResultService.java
02_Backend/app/src/main/java/.../artwork/ArtworkAnalysisController.java
```

변경 후보:

```text
02_Backend/modules/artwork/.../domain/Artwork.java
02_Backend/modules/artwork/.../domain/ArtworkStatus.java
02_Backend/modules/artwork/.../domain/Tag.java
02_Backend/modules/artwork/.../domain/TagCategory.java
02_Backend/modules/artwork/.../service/ArtworkUploadService.java
02_Backend/modules/artwork/.../storage/ArtworkObjectStorage.java
02_Backend/app/src/main/resources/application.yml
02_Backend/.env.example
02_Backend/docs/api-specification.md
02_Backend/docs/database/erd.dbml
02_Backend/docs/database/migration-plan.md
02_Backend/docs/integration-design.md
02_Backend/docs/features/artwork/README.md
```

## 23. 관련 문서

- [Artwork 구현 현황](artwork/README.md)
- [Backend 외부 서비스 연동 설계](../integration-design.md)
- [Backend DB migration 계획](../database/migration-plan.md)
- [Backend API 명세](../api-specification.md)
- FastAPI 구현: `05_ML/app.py`, `05_ML/tagging/router.py`, `05_ML/tagging/schema.py`
