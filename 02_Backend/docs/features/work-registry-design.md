# 작품 지문 온체인 등록 연동 설계

- 상태: Draft
- Jira: [S15P21A302-234](https://ssafy.atlassian.net/browse/S15P21A302-234)
- 브랜치: `feat/BE/work-registry`
- 담당: 서동호
- 최종 수정일: 2026-09-21

## 1. 목적

업로드가 완료되고 서비스의 공개 조건을 충족한 작품에 대해 다음 관계를 SSAFY Chain의 `WorkRegistry` 컨트랙트에 기록한다.

```text
작품 원본 파일 지문
  + 등록 시점의 작품 메타데이터 지문
  + 대표 스타일
  + 생성 출처
  + 창작자 지갑 주소
  -> WorkRegistry.register(...)
```

이미지 원본과 Prompt 본문은 블록체인에 저장하지 않는다. 컨트랙트에는 해시와 최소 메타데이터만 저장하며, PostgreSQL과 MinIO가 서비스 데이터의 저장소 역할을 계속 담당한다.

이 기능은 저작권 또는 법적인 창작자임을 블록체인이 직접 판정하는 기능이 아니다. Spring이 검증한 시점에 특정 작품을 특정 지갑의 작품으로 등록했다는 사실을 사후 변경하기 어렵게 남기는 기능이다.

## 2. 선행 조건과 현재 상태

### 2.1 이미 구현된 것

- `artworks.creator_id`와 `users.wallet_address`로 작품 소유자와 지갑을 연결할 수 있다.
- 작품 업로드 완료 시 원본 바이트를 검사하고 `image_sha256_hash`를 저장한다.
- 작품당 대표 STYLE은 `artwork_tags.primary_style = true`로 조회할 수 있다.
- 일반 작품 업로드는 완료 시 `ANALYSIS_PENDING`과 최초 `ai_analysis_jobs`를 같은 트랜잭션에 저장한다.
- FastAPI 분석 결과와 원본 응답은 `ai_analysis_jobs`에 저장되며, moderation 결과에 따라 작품이 `ACTIVE`, `REVIEW_NEEDED`, `REJECTED`로 전이한다.
- AI STYLE·SUBJECT·MOOD 결과는 `ai_analysis_job_tags`에 보존되고, 공개 승인된 작품에는 AI STYLE이 최종 대표 STYLE로 적용된다.
- Studio 생성 결과는 `GENERATED`, `ANALYSIS_PENDING`, `hidden=true` 작품과 생성 metadata, 최초 AI 분석 Job을 같은 트랜잭션에 저장한다.
- `blockchain_requests`와 `blockchain_transaction_attempts`가 논리 요청과 실제 트랜잭션 시도를 분리해 저장한다.
- `BlockchainRequestType.WORK_REGISTRATION`과 `BlockchainReferenceType.ARTWORK`가 이미 정의돼 있다.
- Listener의 `POST /ops/work/register`와 `WorkRegistry` 컨트랙트가 구현·배포돼 있다.
- 배포된 `WorkRegistry` 주소는 `03_Chain/contracts/deployments/ssafy.json`의 `0xDFad8934269Db69f2736cf3eD9993bE723BB71E1`이다.

### 2.2 최신 코드 반영 상태

`S15P21A302-220`의 블록체인 보상 연동과 FastAPI 작품 분석 연동은 `dev`에 병합됐고, 현재 브랜치에도 반영돼 있다. 따라서 구현은 현재의 공통 `blockchain_requests`·제출·receipt 구조와 `ai_analysis_jobs`를 직접 확장한다.

구현 시작 시점의 확인 결과는 다음과 같다.

- 공통 Listener Client에는 보상 API 두 개만 있고 `/ops/work/register` 메서드는 아직 없다.
- 공통 receipt 서비스는 모든 트랜잭션의 대상 주소를 CrewToken으로 가정한다.
- RPC receipt 모델에는 event log가 없다.
- 최신 DB migration은 `V14__create_studio_generate_jobs.sql`이다. WorkRegistry용 신규 migration은 충돌이 없다면 `V15`를 사용한다.
- `origin`, Keccak-256 hash, metadata snapshot, 온체인 `workId` projection은 아직 구현되지 않았다.

### 2.3 현재 부족한 것

- 현재 저장된 파일 해시는 SHA-256이고, Chain 계약은 Ethereum Keccak-256을 요구한다.
- 작품에 `generated`와 `uploaded`를 구분하는 정본 필드가 없다.
- 일반 업로드의 moderation 결과는 구현됐지만, WorkRegistry 등록 조건에서 최신 성공 Job의 `moderation_status=ok`, `moderation_decision=allow`, `mock_result=false`를 검증하는 로직이 없다.
- Studio 생성 작품의 분석 결과는 일반 업로드와 같은 `ai_analysis_jobs` 정본을 사용한다. 다만 출품·공개 전 `hidden=true`이므로 아직 등록 대상은 아니다.
- 등록 시점의 메타데이터를 고정한 불변 스냅샷과 그 위치가 없다.
- 공통 Listener Client에는 `/ops/work/register` 호출 메서드가 없다.
- 공통 receipt 처리는 현재 요청 종류와 무관하게 CrewToken 주소만 기대하므로 `WorkRegistry` 요청을 처리할 수 없다.
- RPC receipt 모델이 event log를 보존하지 않아 컨트랙트가 발급한 `workId`를 저장할 수 없다.
- Listener의 202 응답은 `txHash`만 반환하며, 온체인 `workId`는 컨펌된 `WorkRegistered` 이벤트에서 얻어야 한다.

## 3. 범위

### 3.1 포함 범위

- 작품 등록용 불변 payload와 멱등 key 생성
- 원본 이미지의 Ethereum Keccak-256 계산 및 저장
- 등록 시점 메타데이터 스냅샷 생성, Keccak-256 계산 및 MinIO 저장
- `POST /ops/work/register` Listener Client 연동
- `WORK_REGISTRATION + ARTWORK + artworkId` 기준 멱등 요청 저장
- Listener 제출과 receipt 상태 추적
- 요청 종류에 따른 기대 컨트랙트 주소 검증
- `WorkRegistered` 이벤트에서 온체인 `workId` 추출
- 작품에 온체인 `workId`와 등록 확정 시각 반영
- 일반 업로드와 Studio 생성 작품이 동일한 AI 분석 정본을 갖도록 최초 분석 Job 생성 경로 정리
- AI 분석 승인과 작품 공개 조건 충족 후 등록 요청 생성 연결
- 등록 상태를 작품 상세 또는 개발용 검증 화면에서 확인할 방법 제공
- 설정, API 명세, ERD와 관련 기능 문서 갱신

### 3.2 제외 범위

- `WorkRegistry` Solidity 컨트랙트 변경 또는 재배포
- Listener의 `/ops/work/register` 구현 변경
- AI 유해성 검사와 스타일 자동 분류 기능 자체
- 법적 저작권 검증
- 지갑 소유권 `personal_sign` 검증
- 이미 온체인에 등록된 작품의 수정 또는 삭제
- IPFS 도입
- 유사 이미지 판별용 perceptual hash
- 범용 Outbox 프레임워크 도입
- 자동 테스트 신규 작성

프로젝트 작업 지침에 따라 자동 테스트는 사용자가 별도로 요청한 경우에만 작성한다. 구현 단계에서는 변경 모듈 컴파일과 수동 검증을 우선한다.

## 4. 온체인 계약

### 4.1 호출 함수

```solidity
function register(
    uint8 styleId,
    bytes32 contentHash,
    bytes32 metadataHash,
    Origin origin,
    address creatorAddress,
    string calldata metadataURI
) external onlyRole(ORACLE_ROLE) returns (uint256 workId)
```

Spring은 개인키를 가지지 않는다. Spring이 Listener에 HTTP 요청을 보내면 `ORACLE_ROLE`을 가진 Listener relayer가 컨트랙트 트랜잭션을 서명한다.

```text
Spring Boot
  -> POST /ops/work/register
  -> chain-listener
  -> WorkRegistry.register(...)
  -> WorkRegistered event
  -> Spring receipt polling
  -> artworks.onchain_work_id 반영
```

### 4.2 컨트랙트가 실제 저장하는 값

```text
workId -> {
  styleId,
  contentHash,
  metadataHash,
  origin,
  creatorAddress,
  metadataURI,
  timestamp
}

contentHash -> workId
```

- `workId`는 1부터 시작하는 컨트랙트 자체 ID이며 `artworks.id`와 다르다.
- 동일 `contentHash`는 창작자가 달라도 두 번째 등록이 거부된다.
- `timestamp`는 Spring이 전달하지 않고 컨트랙트가 `block.timestamp`로 기록한다.
- 온체인 기록은 수정·삭제하지 않는다. 작품을 숨기거나 탈퇴해도 기존 증거는 남는다.

### 4.3 Listener 요청

```http
POST /ops/work/register
X-Internal-Api-Key: ${INTERNAL_KEY}
Content-Type: application/json
```

```json
{
  "styleId": 3,
  "contentHash": "0x<64 hex>",
  "metadataHash": "0x<64 hex>",
  "origin": "uploaded",
  "creatorAddress": "0x<40 hex>",
  "metadataURI": "s3://aicc-artworks/work-metadata/123/0x<metadata-hash>.json"
}
```

성공 응답의 `202`는 체인 확정이 아니라 브로드캐스트 접수만 의미한다.

```json
{
  "txHash": "0x...",
  "status": "pending"
}
```

주요 오류:

| HTTP | code | Backend 처리 |
|---:|---|---|
| 400 | `VALIDATION_ERROR` | 내부 payload 오류로 `REJECTED` |
| 400 | `EMPTY_CONTENT_HASH` | 내부 계산 오류로 `REJECTED` |
| 400 | `EMPTY_METADATA_HASH` | 내부 계산 오류로 `REJECTED` |
| 400 | `INVALID_CREATOR_ADDRESS` | 지갑 데이터 오류로 `REJECTED` |
| 409 | `DUPLICATE_CONTENT` | 전역 중복 작품으로 `REJECTED`; 자동 재시도하지 않음 |
| 503 | `NOT_DEPLOYED` | 환경 설정 오류; 자동 재전송하지 않음 |
| timeout | 응답 없음 | 전송 여부 불명인 `UNKNOWN`; 자동 재전송하지 않음 |

Listener에는 Spring `requestId` 조회·멱등 계약이 없다. timeout 직후 같은 요청을 자동 재전송하면 중복 트랜잭션이 생길 수 있으므로 [BC-OPEN-002](blockchain-open-items.md)를 그대로 따른다.

## 5. 등록 대상 정책

### 5.1 최종 목표

다음 조건을 모두 만족한 작품만 등록한다.

- 업로드가 정상 완료됐다.
- 유해성 검사를 통과했다.
- 대표 스타일이 확정됐다.
- 작품 생성 출처가 확정됐다.
- 창작자 계정에 지갑 주소가 연결돼 있다.
- 작품이 숨김 또는 철회 상태가 아니다.

### 5.2 현재 브랜치에서 사용할 기준

moderation 결과의 정본은 별도 `moderation_logs`가 아니라 **작품의 최신 `ai_analysis_jobs` 성공 행**으로 확정한다. `ArtworkStatus.ACTIVE`만으로는 AI 분석 연동 전에 만들어진 기존 작품이나 다른 저장 경로를 구분할 수 없으므로 단독 승인 근거로 사용하지 않는다.

```text
status == ACTIVE
AND hidden == false
AND 최신 ai_analysis_job.status == SUCCEEDED
AND 최신 ai_analysis_job.tagging_status == ok
AND 최신 ai_analysis_job.mock_result == false
AND (
      (최신 ai_analysis_job.moderation_status == ok
       AND 최신 ai_analysis_job.moderation_decision == allow)   -- 모델이 통과시킴
   OR artwork_review_decisions.approved == true                 -- 사람이 통과시킴 (2026-09-21 추가)
)
AND primary style 존재
AND primary style source == AI
AND creator wallet 존재
```

**moderation 조건이 OR 인 이유.** 모델 판정만 조건으로 두면 배포 환경에서 아무것도 등록되지 않는다. 기본값 `TAG_ENGINE=clip`에는 유해 판정기가 없어 ML이 늘 `failed/review`를 돌려주고 작품은 전부 `REVIEW_NEEDED`로 간다. 관리자가 승인해 `ACTIVE`가 돼도 **잡의 moderation 칸은 그대로 `failed/review`다** — 사람이 승인한 것은 작품이지 잡이 아니다.

잡의 칸을 `ok/allow`로 덮어쓰지 않는다. 덮어쓰면 모델이 실제로 무엇을 말했는지가 사라지고, 나중에 「이 작품은 모델이 통과시킨 것인가 사람이 통과시킨 것인가」를 물을 수 없다. 두 근거를 따로 두고 등록 조건에서 합친다.

태깅 실패 시 사용자 선언 Style을 fallback으로 유지하며 `ACTIVE`가 될 수 있는 현재 정책은 “대표 스타일을 서버가 확정한다”는 온체인 등록 조건을 충족하지 않는다. 따라서 `tagging_status=failed`이거나 대표 STYLE의 source가 `USER`인 작품은 공개될 수 있더라도 WorkRegistry에는 등록하지 않고 후속 재태깅 대상으로 남긴다.

기존 `ACTIVE` 작품 중 AI Job이 없는 행도 자동 등록하지 않는다. 필요한 경우 실제 이미지를 다시 분석해 승인 Job과 AI 대표 스타일을 만든 뒤 등록 대상으로 편입한다.

- `AI_ANALYSIS_ENABLED=true`이고 실제 모델 결과인 경우에만 검수 파이프라인을 운영한다.
- Work registration 자동 트리거는 별도 설정으로 분리하고 기본값은 비활성화한다.
- local 수동 검증도 위 조건을 우회하지 않고 실제 분석 완료 작품만 사용한다.
- mock, moderation 실패, review, block 결과는 실제 Chain에 제출하지 않는다.

## 6. 작품 생성 출처

컨트랙트의 `origin`은 다음 두 값만 허용한다.

| Backend | Listener | 의미 |
|---|---|---|
| `GENERATED` | `generated` | 서비스 Studio가 생성해 Prompt를 서버가 보증할 수 있는 작품 |
| `UPLOADED` | `uploaded` | 사용자가 외부에서 만든 뒤 업로드한 작품 |

일반 작품 업로드 API로 만든 작품은 `UPLOADED`, `StudioGeneratedArtworkAdapter`가 만든 작품은 `GENERATED`로 서버가 지정한다. 사용자가 일반 업로드 API의 request body로 `GENERATED`를 자진 선택하게 하지 않는다.

Studio adapter는 `GENERATED` 출처와 `ANALYSIS_PENDING + hidden=true` 작품, 생성 metadata, 최초 AI 분석 Job을 함께 저장한다. 분석이 성공해도 `hidden=true`인 동안에는 등록하지 않으며, 향후 실제 출품 흐름이 공개 상태로 바꾼 뒤 등록 조건을 다시 평가한다.

DB migration은 기존 행을 `UPLOADED`로 backfill한 뒤 NOT NULL과 CHECK 제약을 적용한다.

## 7. 해시와 메타데이터

### 7.1 contentHash

```text
contentHash = 0x + keccak256(업로드된 원본 파일 바이트)
```

- 기존 `image_sha256_hash`를 Keccak-256으로 다시 해시하지 않는다.
- Java의 `SHA3-256`은 Ethereum의 Keccak-256과 padding 규칙이 다르므로 사용하지 않는다.
- Ethereum Keccak-256을 명시적으로 지원하는 작은 검증된 구현을 사용한다.
- 신규 일반 업로드와 Studio 생성물은 이미지 검사·저장 시 SHA-256과 Keccak-256을 함께 계산해 파일을 다시 읽지 않는다. 구현 완료.
- 기존 작품은 provenance 준비 시 `image_keccak256_hash`가 없을 때만 MinIO 원본을 읽어 계산하고, 작품 행 잠금 뒤 object key 불변 여부를 확인해 저장한다. 구현 완료.
- DB에는 `0x`를 제외한 소문자 64 hex로 저장하고 Listener DTO를 만들 때 `0x`를 붙인다.

기존 SHA-256은 현재 업로드 중복 검사와 파일 식별에 계속 사용한다. 두 해시는 목적이 다르므로 하나를 다른 하나로 대체하지 않는다.

### 7.2 metadataHash

```text
metadataHash = 0x + keccak256(canonical metadata JSON의 UTF-8 bytes)
```

초기 스키마는 현재 Backend에 실제로 존재하는 값만 포함한다.

```json
{
  "schemaVersion": "work-metadata-v1",
  "artworkId": "123",
  "prompt": "작품 생성 Prompt",
  "modelName": "model-name",
  "seed": "12345"
}
```

정책:

- property 순서와 UTF-8 직렬화 형식을 고정한다.
- `null` 필드도 생략하지 않고 명시해 같은 입력이 항상 같은 bytes를 만들게 한다.
- pretty print, 현재 시각, presigned URL처럼 호출마다 바뀌는 값은 포함하지 않는다.
- 대표 스타일과 origin은 컨트랙트의 별도 필드이므로 metadata JSON에 중복하지 않는다.
- Prompt 공개 범위와 가격은 운영 중 변경될 수 있는 판매 정책이므로 v1 hash에서 제외한다.
- 향후 negative prompt나 generation parameters가 실제 DB 정본으로 추가되면 기존 v1을 바꾸지 않고 `work-metadata-v2`를 추가한다.

`canonical metadata JSON`은 hash 계산 후 그대로 저장한다. 나중에 DB 필드가 변경되더라도 등록 당시 bytes를 재현할 수 있어야 한다.

### 7.3 metadataURI

이 브랜치에서는 IPFS를 새로 도입하지 않고 기존 MinIO를 사용한다.

```text
object key = work-metadata/{artworkId}/{metadataHashWithout0x}.json
metadataURI = s3://{bucket}/{objectKey}
```

- metadata object는 서버가 직접 `application/json`으로 저장한다.
- hash가 object key에 포함되므로 같은 hash의 재저장은 멱등하게 취급한다.
- canonical JSON 전용 `JsonMapper`를 사용해 애플리케이션의 전역 pretty-print·직렬화 설정에 영향을 받지 않는다.
- Prompt는 `PRIVATE` 또는 `FOR_SALE`일 수 있으므로 metadata bucket/object를 익명 공개하지 않는다.
- `metadataURI`는 온체인에 공개되지만 실제 object 조회 권한은 별도 접근 정책을 따른다.
- 외부 검증 기능을 만들 때는 권한을 확인한 뒤 snapshot bytes를 제공하고 `metadataHash`와 대조한다.

## 8. 데이터베이스 설계

현재 최신 migration은 `V14__create_studio_generate_jobs.sql`이다. 신규 provenance migration은 병합 직전 최신 `dev`와 번호 충돌이 없는지 다시 확인한 뒤 `V15__add_artwork_provenance.sql`로 추가한다. 이미 적용된 migration 파일은 수정하지 않는다.

### 8.1 artworks 확장

제안 컬럼:

```sql
ALTER TABLE artworks
    ADD COLUMN origin varchar(20),
    ADD COLUMN image_keccak256_hash varchar(64),
    ADD COLUMN onchain_work_id numeric(78, 0),
    ADD COLUMN onchain_confirmed_at timestamptz;
```

제약:

- `origin IN ('GENERATED', 'UPLOADED')`
- 기존 행 `origin = 'UPLOADED'` backfill 후 NOT NULL
- `image_keccak256_hash IS NULL OR image_keccak256_hash ~ '^[0-9a-f]{64}$'`
- `onchain_work_id IS NULL OR onchain_work_id > 0`
- `onchain_work_id` unique
- `onchain_work_id`와 `onchain_confirmed_at`은 둘 다 NULL이거나 둘 다 값이 있어야 함

`txHash`와 요청 상태는 `blockchain_requests` 및 `blockchain_transaction_attempts`가 정본이므로 `artworks`에 중복 저장하지 않는다.

### 8.2 blockchain_requests 사용

```text
requestType   = WORK_REGISTRATION
referenceType = ARTWORK
referenceId   = artworkId 문자열
requestId     = work:register:{artworkId}
```

기존 unique constraint `(request_type, reference_type, reference_id)`가 작품당 하나의 논리 등록 요청만 허용한다.

Spring 내부 멱등 검증용 canonical payload:

```text
WORK_REGISTRATION|v1|{artworkId}|{styleId}|{contentHash}|{metadataHash}|{origin}|{creatorAddress}|{metadataURI}
```

`payload_hash`는 기존 공통 규칙과 동일하게 위 문자열의 SHA-256 lowercase hex다. 이것은 온체인 `contentHash`·`metadataHash`와 다른 Spring 내부 멱등 검사용 값이다.

### 8.3 메타데이터 snapshot 보존

canonical metadata JSON은 MinIO가 원본이고, `blockchain_requests.canonical_payload`에는 Listener 요청을 재현할 모든 필드가 들어간다. 별도 범용 테이블은 만들지 않는다.

MinIO 저장에 성공하고 DB 요청 저장에 실패하면 hash 기반 key의 미참조 object가 남을 수 있다. 이는 덮어쓰기와 중복 트랜잭션보다 안전하며, 후속 운영 정리 대상으로 둔다. DB 트랜잭션 안에서 MinIO 또는 Listener HTTP 호출을 실행하지 않는다.

## 9. Backend 모듈 구조

### 9.1 의존 방향

```text
Artwork / Identity 데이터
        |
        v
app Orchestration
        |
        v
modules:blockchain WorkRegistrationService
        |
        +-> blockchain_requests / attempts
        +-> ChainListenerClient
        +-> ChainRpcClient
```

- `modules:blockchain`은 `Artwork`와 `User` Entity를 직접 참조하지 않는다.
- `app`이 작품, 대표 스타일, 지갑을 조회해 immutable command로 전달한다.
- 작품의 Keccak과 metadata snapshot 생성 책임은 작품 데이터를 소유한 `modules:artwork`에 둔다.
- Blockchain module은 전달받은 payload의 멱등 저장·제출·receipt 추적을 담당한다.

### 9.2 주요 계약 초안

작품 모듈:

```java
public interface ArtworkProvenanceService {

    ArtworkProvenance prepare(long artworkId);
}

public record ArtworkProvenance(
        long artworkId,
        long creatorId,
        String contentHash,
        String metadataHash,
        ArtworkOrigin origin,
        String metadataUri
) {
}
```

실제 단위 2 구현의 `PreparedArtworkProvenance`는 작품 데이터가 소유하는 위 필드만 반환한다. 대표 Style과 지갑은 최신 AI 승인 Job을 검증하는 다음 Orchestration 단위에서 결합한다.

블록체인 모듈:

```java
public interface WorkRegistrationService {

    WorkRegistrationResult request(WorkRegistrationCommand command);
}

public record WorkRegistrationCommand(
        long artworkId,
        int styleId,
        String contentHash,
        String metadataHash,
        String origin,
        String creatorAddress,
        String metadataUri
) {
}
```

Listener Client:

```java
ListenerSubmissionResponse registerWork(WorkRegistrationRequest request);
```

### 9.3 Orchestration

`app`의 Orchestration은 다음 순서로 동작한다.

1. 작품과 최신 AI 분석 Job이 현재 등록 대상인지 확인한다.
2. 창작자 지갑 주소가 연결돼 있는지 확인한다.
3. content hash와 metadata snapshot을 준비한다.
4. `WORK_REGISTRATION` Request를 멱등하게 저장한다.
5. 외부 Listener 제출은 DB commit 이후 별도 제출 서비스가 수행한다.

지갑이 없는 경우 작품 업로드 자체는 성공시킨다. 작품을 롤백하거나 잘못된 0 주소로 등록하지 않고 등록 요청을 보류한다. 지갑 연결이 완료됐을 때 또는 재조정 작업이 실행될 때 다시 요청 생성을 시도한다.

## 10. 요청 생성과 제출 흐름

```text
Artwork AI analysis succeeds / hidden artwork is published
       |
       | DB commit
       v
Work registration orchestration
       |
       +-- 조건 미충족 -> 작품은 유지, 요청 생성 안 함
       |
       +-- metadata object 저장
       |
       +-- blockchain_requests REQUESTED 저장
       v
Submission worker
       |
       +-- REQUESTED -> SUBMITTING (DB 잠금)
       |
       +-- POST /ops/work/register
       |
       +-- 202 -> SUBMITTED + txHash
       +-- 영구 오류 -> REJECTED
       +-- timeout -> UNKNOWN
       v
Receipt polling
       |
       +-- receipt 없음 -> SUBMITTED
       +-- confirmation 미달 -> CONFIRMING
       +-- revert -> VOIDED
       +-- 확정 -> WorkRegistered 검증
                         |
                         +-- artworks.onchain_work_id 저장
                         +-- blockchain request CONFIRMED
```

초기 제출 worker는 Work registration 전용으로 작게 구현한다. 범용 Outbox나 모든 Blockchain request를 처리하는 추상 worker로 먼저 확장하지 않는다.

## 11. receipt와 WorkRegistered 이벤트

### 11.1 기대 컨트랙트 검증

현재 공통 receipt 서비스는 모든 요청의 `to` 주소를 CrewToken 주소와 비교한다. 다음처럼 요청 종류에 따라 기대 주소를 선택하도록 변경해야 한다.

| Request Type | 기대 contract |
|---|---|
| `ACCRUED_REWARD` | CrewToken |
| `SESSION_REWARD` | CrewToken |
| `GAME_REWARD` | CrewToken |
| `WORK_REGISTRATION` | WorkRegistry |

설정에 다음 값을 추가한다.

```yaml
aicc:
  blockchain:
    contracts:
      crew-token-address: ${CONTRACT_TOKEN_ADDRESS:}
      work-registry-address: ${CONTRACT_WORK_ADDRESS:}
```

`BLOCKCHAIN_ENABLED=true`이면 두 주소의 형식을 검증한다. relayer 개인키는 Spring 설정에 추가하지 않는다.

### 11.2 event log 검증

`WORK_REGISTRATION` receipt가 성공해도 기대한 `WorkRegistered` event가 없으면 등록 확정으로 처리하지 않는다.

검증 항목:

- log의 `address`가 설정된 WorkRegistry 주소와 일치한다.
- `topic0`가 `WorkRegistered(uint256,uint8,address,bytes32,bytes32,uint8,string,uint40)` event signature와 일치한다.
- indexed `workId`, `styleId`, `creatorAddress`가 요청 payload와 일치한다.
- `workId > 0`이다.
- 동일 receipt에 일치하는 event가 정확히 하나다.

검증이 끝난 뒤 같은 DB 트랜잭션에서 다음 두 상태를 함께 반영한다.

```text
artworks.onchain_work_id = event.workId
artworks.onchain_confirmed_at = Backend가 receipt 확정을 반영한 시각
blockchain_requests.status = CONFIRMED
```

중간 실패 후 재실행돼도 같은 `workId`를 다시 반영하면 성공하고, 다른 `workId`가 이미 저장돼 있으면 충돌로 중단한다.

## 12. 동시성·멱등성·복구

### 12.1 같은 작품의 동시 요청

- `work:register:{artworkId}`를 고정 requestId로 사용한다.
- `(WORK_REGISTRATION, ARTWORK, artworkId)` unique constraint를 최종 방어선으로 사용한다.
- 같은 payload 재요청은 기존 Request를 반환한다.
- 같은 artworkId에 다른 payload가 들어오면 `IDEMPOTENCY_CONFLICT`로 거부한다.

등록 요청이 만들어진 뒤 대표 스타일, Prompt 또는 creator wallet이 바뀌더라도 기존 payload를 자동으로 덮어쓰지 않는다. 온체인 등록은 불변이므로 수정 정책이 필요하면 새 컨트랙트 기능 또는 별도 정정 기록으로 다룬다.

### 12.2 제출 경쟁

- Request 행을 잠그고 `REQUESTED -> SUBMITTING` 전이에 성공한 worker만 Listener를 호출한다.
- DB 트랜잭션을 끝낸 뒤 외부 HTTP를 호출한다.
- receipt polling은 기존 예약·잠금 패턴을 재사용한다.

### 12.3 불명확한 결과

- read timeout은 Listener가 tx를 보냈을 가능성이 있으므로 `UNKNOWN`으로 남긴다.
- Listener에 requestId 조회 계약이 생기기 전에는 자동 재전송하지 않는다.
- `DUPLICATE_CONTENT`를 현재 작품의 성공으로 간주하지 않는다. 기존 온체인 work가 다른 사용자 소유일 수 있기 때문이다.
- `VOIDED`, `REJECTED`, `UNKNOWN` 작품은 갤러리에서 삭제하지 않는다. 작품 서비스 상태와 체인 등록 상태는 분리한다.

### 12.4 누락 복구

다음 대상을 제한된 batch로 다시 스캔할 수 있는 reconciliation 기능을 둔다.

- 등록 조건을 만족하지만 `WORK_REGISTRATION` Request가 없는 작품
- `CONFIRMED` Request인데 `onchain_work_id` 반영이 끝나지 않은 작품
- 지갑 미연결 때문에 보류됐다가 이후 지갑이 연결된 작품

reconciliation은 새 payload를 만들기 전에 기존 Request를 먼저 조회하며, 이미 terminal 상태인 요청을 임의로 되돌리지 않는다.

## 13. 운영 API와 수동 확인

### 13.1 운영 API

작품 등록은 사용자가 별도 버튼으로 실행하는 기능이 아니라 업로드·검수 완료 후 발생하는 내부 후속 처리다. 따라서 신규 공개 쓰기 API를 기본 설계에 추가하지 않는다.

기존 작품 상세 응답에는 필요하면 다음 읽기 정보만 추가한다.

```json
{
  "provenance": {
    "status": "CONFIRMED",
    "txHash": "0x...",
    "onchainWorkId": "7",
    "registeredAt": "2026-09-17T12:00:00Z"
  }
}
```

상태가 없거나 사용자가 지갑을 연결하지 않은 작품은 `provenance`를 `null` 또는 명시적인 대기 상태로 반환한다. 실제 DTO 형태는 기존 작품 상세 하위 호환성을 확인한 뒤 결정한다.

### 13.2 local 검증 화면

기존 `/dev/blockchain-test`에 작품 등록 검증 영역을 추가하는 방안을 사용한다.

- 화면은 local 프로필에서만 열린다.
- `/dev/auth-test`의 실제 업로드·FastAPI 분석으로 `SUCCEEDED + ACTIVE` 작품을 먼저 만든다.
- `/dev/blockchain-test`에서 작품 ID를 입력하면 실제 작품·최신 AI Job·지갑·AI 대표 스타일·hash 준비 결과를 조회한다.
- 실제 Chain 등록 버튼은 경고와 2단계 확인을 거친다.
- 요청 중 버튼을 비활성화한다.
- 버튼은 별도 가짜 저장 로직이 아니라 실제 `WorkRegistrationService`를 호출한다.
- 화면에 PostgreSQL과 MinIO가 변경되고 실제 체인 트랜잭션이 발생한다는 점을 표시한다.
- 분석 승인 조건을 대신하는 임시 `/dev/**` API는 만들지 않는다. local 화면도 실제 `ai_analysis_jobs` 승인 결과를 사용한다.
- 자동 등록 트리거가 아직 연결되지 않은 구현 중간 단계에만 local 전용 수동 등록 API를 허용한다. 이 API는 실제 `WorkRegistrationService`를 호출하고 자동 트리거 연결과 함께 제거한다.

확인 위치:

```sql
SELECT id, origin, image_keccak256_hash,
       onchain_work_id, onchain_confirmed_at
FROM artworks
WHERE id = :artworkId;

SELECT request_id, request_type, reference_type, reference_id,
       status, final_attempt_id, completed_at
FROM blockchain_requests
WHERE request_type = 'WORK_REGISTRATION'
  AND reference_id = CAST(:artworkId AS varchar);

SELECT attempt_no, status, tx_hash, block_number,
       confirmation_count, error_code
FROM blockchain_transaction_attempts
WHERE blockchain_request_id = :blockchainRequestId
ORDER BY attempt_no;
```

## 14. 설정

제안 환경 변수:

```text
BLOCKCHAIN_ENABLED=false
WORK_REGISTRATION_ENABLED=false
WORK_REGISTRATION_SUBMISSION_DELAY=5s
WORK_REGISTRATION_SUBMISSION_BATCH_SIZE=10
WORK_REGISTRATION_RECONCILIATION_DELAY=1m
WORK_REGISTRATION_RECONCILIATION_BATCH_SIZE=20
CONTRACT_WORK_ADDRESS=
MINIO_BUCKET=aicc-artworks
```

정책:

- `BLOCKCHAIN_ENABLED=false`이면 Listener 및 RPC Bean을 만들지 않는다.
- `WORK_REGISTRATION_ENABLED=false`이면 자동 요청 생성과 제출 worker를 실행하지 않는다.
- 실제 Chain 검증 시 두 값을 모두 `true`로 설정한다.
- Work registration이 활성화됐는데 contract 주소 또는 `INTERNAL_KEY`가 없으면 애플리케이션 시작을 실패시킨다.
- contract 주소, txHash, requestId는 로그에 남길 수 있지만 API key, Prompt, 지갑과 사용자 계정의 직접 연결 정보는 불필요하게 로그에 남기지 않는다.

## 15. 구현 단위

한 번에 전체 기능을 구현하지 않고 다음 단위로 나눈다. 각 단위가 끝날 때 사용자가 변경을 검토하고 직접 커밋한다.

### 단위 1 — 공통 계약과 저장 필드

- WorkRegistry contract 설정 추가
- 작품 origin, Keccak hash, 온체인 결과 컬럼 migration 및 Entity 반영
- 기존 작품 `UPLOADED` backfill
- 일반 업로드·Studio 저장 경로에서 origin 지정
- 문서와 ERD 반영

수동 확인: migration 적용, 애플리케이션 기동, 기존 작품 조회.

### 단위 2 — Provenance snapshot과 hash

- 원본 bytes의 Ethereum Keccak-256 계산
- canonical metadata v1 생성
- MinIO metadata object 저장
- 기존 작품 lazy hash 계산

구현 완료. 신규 일반 업로드와 Studio 생성물은 완료 시 Keccak-256을 저장한다. Studio 생성물에는 provenance snapshot에 필요한 Prompt·model·seed metadata도 함께 저장한다. 기존 metadata가 없는 legacy 행은 canonical JSON에 해당 값을 명시적인 `null`로 보존한다.

수동 확인: 같은 작품을 반복 준비했을 때 같은 두 hash와 같은 object key가 나오는지 확인.

### 단위 3 — WORK_REGISTRATION 요청 생성

- `WorkRegistrationPayload`와 멱등 검증
- `blockchain_requests` 원자적 insert
- 작품·최신 AI 승인 Job·지갑·AI 대표 스타일을 조합하는 app Orchestration
- Studio 생성 작품의 최초 AI 분석 Job 생성 경로 정리
- 지갑 없음과 등록 조건 미충족 처리

구현 완료. AI 결과 트랜잭션이 commit된 뒤 event listener가 실행되며,
`BLOCKCHAIN_ENABLED=true`와 `WORK_REGISTRATION_ENABLED=true`일 때만 자동 요청 생성을 시도한다.
provenance 준비 전 읽기 검증과 준비 후 잠금 재검증을 모두 수행하며, 두 검증 사이에 작품이
숨겨지거나 승인 조건이 바뀌면 Request를 만들지 않는다. Listener HTTP 제출은 다음 단위다.

Studio 생성물은 작품·생성 metadata·revision 1 AI Job을 같은 트랜잭션에서 저장한다.
Studio 작품은 분석이 성공해도 `hidden=true`이므로 출품으로 공개되기 전에는 Work registration
Request를 만들지 않는다.

수동 확인: 같은 작품을 두 번 요청해 Request가 한 행만 생기는지 확인.

### 단위 4 — Listener 제출

- `ChainListenerClient.registerWork`
- Work 전용 submission service와 worker
- 202, 4xx, 409, 503, timeout 상태 처리

구현 완료. `REQUESTED` Work registration Request를 제한된 batch로 조회한 뒤 DB 잠금 안에서
Attempt를 만들고 제출 상태를 선점한다. Listener의 202 응답은 `SUBMITTED`, 명확한 영구 오류는
`REJECTED`, timeout과 일시적인 서버 오류처럼 처리 결과를 확정할 수 없는 경우는 `UNKNOWN`으로
기록한다. `UNKNOWN`은 이미 체인에 제출됐을 가능성이 있으므로 자동 재전송하지 않는다.

제출 worker는 `BLOCKCHAIN_ENABLED=true`와 `WORK_REGISTRATION_ENABLED=true`일 때만 동작한다.
`WORK_REGISTRATION_SUBMISSION_DELAY`와 `WORK_REGISTRATION_SUBMISSION_BATCH_SIZE`로 실행 간격과
한 번에 처리할 요청 수를 제한한다. receipt와 event 확정은 다음 단위다.

수동 확인: Listener 연결 환경에서 `txHash`, Request와 Attempt 상태 확인.

### 단위 5 — receipt event 확정

- RPC receipt log 모델 확장
- request type별 contract 검증
- `WorkRegistered` event 검증 및 workId 추출
- 작품 온체인 결과와 Request 확정의 원자적 반영

구현 완료. JSON-RPC receipt의 event log를 보존하고 Request 종류에 따라 CrewToken 또는
WorkRegistry 주소를 검증한다. Work registration은 정확히 하나의 `WorkRegistered` 이벤트에서
양수 `workId`를 추출하고, indexed `styleId`와 `creatorAddress`가 요청 payload와 일치할 때만
확정한다. 작품의 `onchain_work_id`·`onchain_confirmed_at` 반영과 Request·Attempt의
`CONFIRMED` 전이는 하나의 DB 트랜잭션에서 수행한다.

같은 `workId`의 재반영은 허용하지만 다른 `workId`가 이미 연결된 작품은 중단한다. 누락
projection reconciliation은 다음 단위에서 수동 확인 경로와 함께 구현한다.

수동 확인: confirmations 이후 `CONFIRMED`, `onchain_work_id`, explorer/RPC 값을 대조.

### 단위 6 — 사람이 확인할 경로와 문서 정리

- 누락 projection reconciliation
- 기존 local 검증 화면을 실제 운영 서비스 경로에 연결
- 작품 상세 provenance 조회 여부 결정·반영
- API 명세, `.env.example`, DB 문서 갱신
- 임시 local API의 제거 조건 명시

구현 완료. ID cursor와 제한된 batch를 사용하는 reconciliation worker가 다음 누락을 복구한다.

- AI 승인 후 일시 오류 또는 당시 지갑 미연결로 Request가 없는 공개 작품
- `CONFIRMED` Request가 있지만 작품의 `onchain_work_id` projection이 비어 있는 부분 실패

두 번째 경우에는 저장된 txHash로 receipt를 다시 조회하고 기존 block hash·WorkRegistry 주소·
confirmations·`WorkRegistered` 이벤트를 다시 검증한 뒤 projection만 멱등 반영한다. RPC 호출은
DB 트랜잭션 밖에서 수행한다.

공개 운영 API `GET /api/works/{workId}/provenance`를 추가해 hash, Request 상태, txHash,
confirmation 수와 온체인 workId를 조회할 수 있다. local 전용 `/dev/blockchain-test` 화면은
이 실제 `/api/**`만 호출하며 별도의 `/dev/**` 업무 API나 수동 등록 우회 버튼을 만들지 않는다.
조회 버튼은 중복 실행 중 비활성화되고, 실제 체인 제출은 AI 승인 후 자동으로 발생한다는 경고를
화면에 표시한다.

수동 확인: 브라우저에서 중복 클릭 방지, 실제 tx 경고, 상태 전이를 확인.

## 16. 최소 검증 계획

프로젝트 작업 지침에 따라 자동 테스트를 새로 만들거나 전체 테스트 모음을 실행하지 않는다.

각 구현 단위에서 다음처럼 직접 관련된 검증만 실행한다.

| 변경 | 최소 검증 |
|---|---|
| Artwork Entity·migration | app compile 또는 local 기동 시 Flyway + ddl validation |
| Artwork hash·storage | artwork module compile, local 검증 화면의 반복 hash 비교 |
| Blockchain Client·payload | blockchain module compile |
| app Orchestration·Controller | app compile |
| 실제 체인 제출 | local 프로필 수동 호출, DB와 txHash 확인 |
| receipt 확정 | confirmations 이후 DB, RPC receipt와 WorkRegistry event 대조 |

검증 명령을 실행하기 전에 어떤 항목을 확인하는지 사용자에게 알린다. Chain 환경이나 MinIO가 없어 검증하지 못한 항목은 성공으로 추측하지 않고 완료 보고에 남긴다.

## 17. 완료 조건

- [x] 최신 AI Job이 실제 결과로 moderation allow를 확정하고 AI 대표 스타일을 적용한 작품만 등록 대상이 된다.
- [x] 일반 업로드와 Studio 생성 작품 모두 최초 AI 분석 Job과 명시적인 origin을 가진다.
- [x] 등록 대상 작품만 Work registration Request를 만들 수 있다.
- [x] 창작자 지갑이 없으면 0 주소 등록 또는 작품 업로드 롤백이 발생하지 않는다.
- [x] 원본 파일 bytes의 Ethereum Keccak-256이 contentHash로 사용된다.
- [x] 등록 당시 canonical metadata bytes와 metadataHash를 재현할 수 있다.
- [x] 같은 작품의 동시·반복 요청이 하나의 논리 Request로 수렴한다.
- [x] Listener 202를 최종 성공으로 처리하지 않는다.
- [x] timeout 결과를 `UNKNOWN`으로 보존하고 자동 중복 전송하지 않는다.
- [x] receipt의 `to` 주소가 WorkRegistry 주소인지 검증한다.
- [x] `WorkRegistered` event의 workId, styleId, creatorAddress를 요청과 대조한다.
- [x] 컨트랙트 workId가 `artworks.onchain_work_id`에 저장되고 receipt 확정 반영 시각이 `onchain_confirmed_at`에 저장된다.
- [x] txHash와 상태의 정본은 공통 Blockchain Request/Attempt에만 존재한다.
- [x] `DUPLICATE_CONTENT`를 다른 사용자 작품의 성공으로 오인하지 않는다.
- [x] local 검증 화면은 실제 외부 상태 변경 경고와 조회 중 중복 클릭 방지를 제공한다.
- [x] 관련 API·DB·환경 변수 문서가 실제 코드와 일치한다.

## 18. 미결정 및 후속 사항

### 18.1 moderation 정본 — 확정

WorkRegistry 등록 시점의 moderation 정본은 최신 `ai_analysis_jobs` 행으로 사용한다. `ArtworkStatus.ACTIVE`는 공개 상태를 빠르게 거르는 조건이고, 실제 승인 근거는 다음 조합이다.

- Job `SUCCEEDED`
- `moderation_status=ok`
- `moderation_decision=allow`
- `mock_result=false`
- `tagging_status=ok`
- 현재 대표 STYLE `source=AI`
- moderation을 **모델이나 관리자 중 하나가** 통과시켰을 것

~~별도 `moderation_logs` 테이블은 이번 기능을 위해 추가하지 않는다. 관리자 수동 검토가 구현되어 `REVIEW_NEEDED` 작품을 승인할 수 있게 되면 관리자 ID·사유·승인 시각을 보존하는 별도 감사 기록과 등록 조건을 후속 설계한다.~~

**2026-09-21 해소.** `artwork_review_decisions`(V17)가 관리자 ID·사유·메모·결정 시각을 보존하고, 등록 조건은 위 18.1의 OR로 확장했다. `REVIEW_NEEDED` 상태 자체는 여전히 등록하지 않는다 — 승인으로 `ACTIVE`가 된 뒤에만 후보가 된다.

승인 시 `ArtworkReviewDecisionService`가 `ai_analysis_job_tags`의 AI 태그를 `artwork_tags`로 옮긴다. 이것이 없으면 대표 STYLE의 `source`가 `USER`로 남아 위 조건에서 걸러진다.

### 18.2 대표 스타일 변경 시점

온체인 등록 후 대표 스타일을 수정하면 DB와 온체인 값이 달라진다. 다음 정책 중 하나를 후속 합의해야 한다.

- 등록 전에만 스타일 수정 허용
- 온체인 등록된 작품의 스타일 수정 금지
- UI에는 현재 스타일과 등록 당시 스타일을 구분해 표시

컨트랙트에는 수정 함수가 없으므로 기존 온체인 값을 덮어쓰는 방식은 사용할 수 없다.

### 18.3 metadata 접근 정책

Prompt가 `PRIVATE` 또는 `FOR_SALE`인 경우 metadata object를 공개하면 안 된다. 이번 브랜치는 private MinIO URI를 기록하고 snapshot을 보존하는 데까지만 담당한다. 구매 후 열람과 외부 검증 API는 PaidUnlock Story에서 접근 권한과 함께 설계한다.

### 18.4 Listener requestId 계약

`BC-OPEN-002`가 해결되기 전 `UNKNOWN`의 안전한 자동 복구는 불가능하다. Listener가 requestId 기반 조회·멱등 계약을 제공하면 수동 운영 확인을 자동 reconciliation으로 교체한다.

## 19. 예상 변경 파일

실제 클래스명은 구현 시 기존 모듈 패턴에 맞춰 확정한다. migration은 병합 직전 충돌이 없다면 현재 최신 V14 다음인 V15를 사용한다.

신규 후보:

```text
02_Backend/docs/features/work-registry-design.md
02_Backend/app/src/main/resources/db/migration/V15__add_artwork_provenance.sql
02_Backend/modules/artwork/src/main/java/.../domain/ArtworkOrigin.java
02_Backend/modules/artwork/src/main/java/.../service/ArtworkProvenanceService.java
02_Backend/modules/blockchain/src/main/java/.../application/WorkRegistrationPayload.java
02_Backend/modules/blockchain/src/main/java/.../application/WorkRegistrationService.java
02_Backend/modules/blockchain/src/main/java/.../application/WorkRegistrationSubmissionService.java
02_Backend/modules/blockchain/src/main/java/.../client/WorkRegistrationRequest.java
02_Backend/app/src/main/java/.../blockchain/WorkRegistrationOrchestrationService.java
02_Backend/app/src/main/java/.../studio/adapter/StudioGeneratedArtworkAdapter.java
```

변경 후보:

```text
02_Backend/modules/artwork/.../domain/Artwork.java
02_Backend/modules/artwork/.../storage/ArtworkObjectStorage.java
02_Backend/modules/artwork/.../storage/S3ArtworkObjectStorage.java
02_Backend/modules/artwork/.../storage/ArtworkImageInspector.java
02_Backend/modules/blockchain/.../client/ChainListenerClient.java
02_Backend/modules/blockchain/.../client/RestChainListenerClient.java
02_Backend/modules/blockchain/.../client/RpcTransactionReceipt.java
02_Backend/modules/blockchain/.../client/JsonRpcChainRpcClient.java
02_Backend/modules/blockchain/.../application/BlockchainReceiptService.java
02_Backend/modules/blockchain/.../application/BlockchainReceiptTransaction.java
02_Backend/modules/blockchain/.../config/BlockchainProperties.java
02_Backend/app/src/main/resources/application.yml
02_Backend/.env.example
02_Backend/docs/api-specification.md
02_Backend/docs/database/erd.dbml
02_Backend/docs/database/migration-plan.md
```

## 20. 관련 문서

- [Blockchain Client 및 가입 보상 연동 설계](blockchain-client-design.md)
- [블록체인 연동 후속 확인 사항](blockchain-open-items.md)
- [Artwork 구현 현황](artwork/README.md)
- [지갑 주소 저장 설계](wallet-address-design.md)
- [Backend DB migration 계획](../database/migration-plan.md)
- [Chain API 명세 v2](../../../03_Chain/docs/Chain_API_명세_v2.md)
- [Chain Backend 연동 요청](../../../03_Chain/docs/백엔드_연동_요청.md)
- [WorkRegistry 컨트랙트](../../../03_Chain/contracts/contracts/WorkRegistry.sol)
