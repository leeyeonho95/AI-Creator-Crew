# Frontend API 계약 보완 설계

- 상태: 설계 완료
- 브랜치: `fix/BE/frontend-api-contract`
- 담당 모듈: `modules:artwork`, `app`, 문서
- 기준 브랜치: `dev` (`4660fd5`, `feat/BE/blockchain-reward` 병합 이후)
- 최종 수정일: 2026-09-18

## 1. 목적

Frontend가 실제 Backend API를 연결하면서 확인한 계약 불일치와 작품 업로드 복구 문제를 수정한다.
새로운 서비스 기능을 이 브랜치에 추가하지 않고, 이미 구현된 Identity·Artwork·Blockchain 연동의
외부 계약을 실제 운영 설정과 일치시키는 것이 목적이다.

이번 작업의 핵심 결과는 다음과 같다.

1. 판매 Prompt 가격을 JavaScript에서 손실 없이 읽을 수 있는 문자열로 반환한다.
2. Presigned PUT URL이 만료되거나 업로드가 실패해도 새로운 작품을 만들지 않고 같은 `workId`로 재시도한다.
3. 환경별 CSRF Cookie 이름과 확정된 보상 상태 코드를 Frontend 계약에 명시한다.
4. 확정된 7종 화풍으로 전환하되 기존 Style ID의 의미와 온체인 기록을 훼손하지 않는다.

## 2. 관련 문서와 정본

| 구분 | 문서/코드 | 이 설계에서 사용하는 내용 |
|---|---|---|
| 전체 API | [api-specification.md](../api-specification.md) | `/api/works`, `/api/styles`, CSRF, Prompt 응답 |
| Frontend 계약 | [frontend-api-contract.md](../frontend-api-contract.md) | 실제 Frontend가 의존하는 인증·응답 계약 |
| Artwork 현황 | [artwork/README.md](artwork/README.md) | 작품 상태, Style·Tag 정본, Evaluation 의존성 |
| Evaluation 연동 | [evaluation/artwork-integration.md](evaluation/artwork-integration.md) | 대표 Style과 Rating·후보 조회의 결합 |
| 보상 연동 | [blockchain-reward-design.md](blockchain-reward-design.md) | `withheldReason` 확정 코드와 잔액 정책 |
| 운영 설정 | `application-local.yml`, `application-prod.yml`, `06_Infra/docker-compose.*.yml` | 환경별 CSRF Cookie 이름 |
| 실행 코드 | `ArtworkUploadService`, `ArtworkUploadController`, `WorkDetailResponse` | 현재 업로드와 Prompt 응답 동작 |

문서와 코드가 충돌하면 현재 `dev` 실행 코드를 우선한다. Style ID의 온체인 의미는 이미 기록된 값을
사후 변경할 수 없으므로 Blockchain 문서와 컨트랙트의 불변 조건을 함께 따른다.

## 3. 현재 상태와 문제

### 3.1 Prompt 가격

- 업로드 요청의 `promptPriceRaw`는 문자열이다.
- DB의 `artwork_generation_metadata.prompt_price_raw`는 큰 정수를 보존한다.
- 상세 응답의 `PromptResponse.price`만 `BigInteger`여서 JSON 숫자로 직렬화된다.
- JavaScript의 안전 정수 범위를 넘으면 Frontend에서 값이 손실될 수 있다.

### 3.2 작품 업로드

현재 업로드 흐름은 다음과 같다.

```text
POST /api/works
  -> UPLOAD_PENDING 작품·Metadata·Tag 저장
  -> 전용 object key와 15분 Presigned PUT URL 반환

Browser PUT object

POST /api/works/{workId}/upload-complete
  -> 객체 크기·Content-Type·이미지 내용 검증
  -> ACTIVE 전환
```

문제는 다음과 같다.

- PUT 또는 완료 요청 실패 후 URL만 다시 발급하는 API가 없다.
- URL이 만료되면 Frontend가 `POST /api/works`부터 반복해 Pending 작품이 누적된다.
- 현재 완료 API는 URL 만료 시각이 지났다는 이유만으로 이미 정상 업로드된 객체도 거절한다.
- `UPLOAD_EXPIRED` 상태는 정의돼 있지만 실제 만료 전이와 정리 정책은 구현되지 않았다.

### 3.3 CSRF

운영 설정은 환경 충돌을 방지하기 위해 Cookie 이름을 다르게 사용한다.

| 환경 | Cookie 이름 | 요청 Header |
|---|---|---|
| local | `AICC_XSRF_TOKEN` | `X-XSRF-TOKEN` |
| dev | `AICC_DEV_XSRF_TOKEN` | `X-XSRF-TOKEN` |
| prod | `AICC_XSRF_TOKEN` | `X-XSRF-TOKEN` |

하지만 API 문서는 `AICC_XSRF_TOKEN` 하나만 설명해 dev 상태 변경 요청에서 혼동이 생긴다.

### 3.4 보상 상태

`feat/BE/blockchain-reward` 병합으로 `withheldReason`은 사용자 문구가 아닌 상태 코드로 확정됐다.
구현은 완료됐으므로 이번 브랜치에서는 계약 누락 여부만 확인한다.

### 3.5 Style 카탈로그

현재 V4 Migration은 과거 8종 Style을 seed한다. 기획은 다음 7종으로 확정됐다.

```text
사실적 / 애니 / 일러스트 / 수채화 / 3D 렌더 / 그래픽 / 픽셀아트
```

Style ID는 작품뿐 아니라 투표·Rating·랭킹·시즌 봉인·WorkRegistry 등록에 사용되므로 기존 ID에
다른 의미를 덮어쓰거나 재사용하면 안 된다.

## 4. 범위

### 4.1 확정 포함 범위

1. `PromptResponse.price` 문자열 직렬화
2. 기존 Pending 작품의 Presigned PUT URL 재발급 API
3. URL 만료 후에도 이미 저장된 정상 객체의 업로드 완료 허용
4. 재발급 시 소유자·상태 검증과 만료 시각 갱신
5. CSRF 환경별 Cookie 계약 문서화
6. `withheldReason` 확정 코드의 Frontend 계약 확인
7. 관련 전체 API 및 Artwork 문서 갱신

### 4.2 조건부 포함 범위

Style 7종 전환은 Style 7·8을 참조하는 실제 작품 데이터가 없거나, 기존 작품 처리 정책이 확정된
경우에만 이번 브랜치에서 수행한다.

- 새 Flyway Migration으로 표시명·정렬·활성 상태 변경
- `픽셀아트`를 새 ID로 추가
- `GET /api/styles`에서 활성 Style만 반환
- 기존 V4 Migration은 수정하지 않음

### 4.3 제외 범위

- `primaryStyleId` nullable 전환과 FastAPI 자동 분류
- Mentoring 첨부 작품 접근 권한
- Notification API
- 월별 작품·창작자·내 랭킹
- 사용자 프로필 이미지
- `CrewToken.balanceOf` 기반 토큰 잔액 조회
- `GET /api/users/me/works`
- 시연 데이터 seed
- 오래된 Pending 행과 MinIO 객체의 자동 삭제
- 새로운 자동 테스트 작성

제외 기능은 기존 계약 수정이 아니라 별도 도메인 기능이다. 특히 대표 Style 자동 분류는 작품 상태,
Evaluation 후보 노출, WorkRegistry 등록 시점을 함께 설계해야 하므로 이번 브랜치에서 임시 구현하지 않는다.

## 5. 확정 설계

### 5.1 Prompt 가격 응답

내부 타입과 DB 타입은 `BigInteger`를 유지하고 HTTP 응답 경계에서만 문자열로 변환한다.

```java
public record PromptResponse(
        String visibility,
        String text,
        String model,
        String price
) {
}
```

`FOR_SALE` 응답:

```json
{
  "visibility": "for_sale",
  "text": null,
  "model": null,
  "price": "1000000000000000000"
}
```

`PUBLIC`과 `PRIVATE`의 `price`는 기존처럼 `null`이며 `@JsonInclude`에 따라 생략될 수 있다.

변경하지 않는 항목:

- 업로드 요청 `promptPriceRaw`: 문자열 유지
- Domain과 Repository의 `BigInteger`: 유지
- DB 컬럼: 유지
- 가격 유효성 검사: 양의 정수 규칙 유지

### 5.2 업로드 URL 재발급 API

```http
POST /api/works/{workId}/upload-url
Cookie: <access-token>, <csrf-token>
X-XSRF-TOKEN: <csrf-token>
```

요청 Body는 없다. 응답은 최초 업로드 준비 응답과 같은 업로드 Target 구조를 사용한다.

```json
{
  "data": {
    "workId": "123",
    "status": "UPLOAD_PENDING",
    "upload": {
      "method": "PUT",
      "url": "https://storage.example/...",
      "expiresAt": "2026-09-18T10:15:00Z",
      "requiredHeaders": {
        "Content-Type": "image/png"
      }
    }
  }
}
```

응답 DTO는 최초 준비와 재발급이 동일한 계약을 사용하도록 공통 Upload Target 응답을 재사용한다.
새 DTO를 만들더라도 JSON 구조는 달라지지 않는다.

#### 처리 순서

1. `workId`로 작품을 조회한다.
2. 현재 사용자의 작품인지 확인한다.
3. 상태가 `UPLOAD_PENDING`인지 확인한다.
4. 저장된 Content-Type과 기존 object key로 새 Presigned URL을 만든다.
5. `upload_expires_at`을 새 URL의 만료 시각으로 갱신한다.
6. 같은 `workId`, object key와 새 URL을 반환한다.

다른 사용자의 작품도 `404 RESOURCE_NOT_FOUND`로 처리해 존재 여부를 노출하지 않는다.

#### 상태별 결과

| 작품 상태 | 결과 |
|---|---|
| `UPLOAD_PENDING` | 새 URL 발급, 만료 시각 갱신 |
| `ACTIVE` | `409 UPLOAD_ALREADY_COMPLETED` |
| `UPLOAD_EXPIRED` | 이번 범위에서는 `409 UPLOAD_NOT_REFRESHABLE` |
| `WITHDRAWN` | `409 UPLOAD_NOT_REFRESHABLE` |
| 없음/다른 사용자 소유 | `404 RESOURCE_NOT_FOUND` |

현재 자동 만료 전이가 없으므로 정상 API 흐름에서는 기존 Pending의 만료 시각이 지나도 상태는
`UPLOAD_PENDING`이다. 따라서 만료된 URL도 같은 API에서 재발급할 수 있다.

### 5.3 업로드 완료와 URL 만료

`upload_expires_at`은 Presigned PUT 권한의 만료 시각이지 서버에 이미 저장된 객체의 유효기간이 아니다.
따라서 완료 요청에서 현재 시각과 `upload_expires_at`을 비교해 거절하는 로직을 제거한다.

완료 요청은 다음 사실만 검증한다.

1. 작품 소유자와 상태
2. object key에 객체가 존재하는지
3. 선언한 크기와 실제 크기가 같은지
4. 선언한 Content-Type과 실제 Content-Type이 같은지
5. 실제 이미지 형식과 최소 크기
6. 동일 창작자의 중복 이미지 SHA-256

결과는 다음과 같다.

- PUT 성공 후 완료 요청만 늦은 경우: 기존 작품을 `ACTIVE`로 전환
- PUT URL이 만료돼 객체가 없는 경우: `UPLOAD_OBJECT_NOT_FOUND`, URL 재발급 후 재시도
- 이미 `ACTIVE`인 작품: 기존 응답을 다시 반환하는 멱등 성공

### 5.4 업로드 상태 전이

```text
                 POST /api/works
                        |
                        v
                UPLOAD_PENDING
                  |          |
       URL 재발급 |          | upload-complete + 검증 성공
       같은 상태 |          v
                  +-------> ACTIVE

UPLOAD_EXPIRED 자동 전이와 객체 삭제는 후속 운영 정책
```

이번 브랜치에서는 실패할 때마다 새 Pending 작품을 만드는 원인을 제거한다. 기존에 누적된 Pending 행을
삭제하거나 만료시키지는 않는다.

### 5.5 동시성과 멱등성

#### URL 재발급

- `Artwork.version`의 낙관적 잠금을 유지한다.
- 같은 작품에 동시 재발급이 발생하면 마지막 DB 갱신만 성공하도록 한다.
- 낙관적 잠금 충돌은 `409 CONFLICT`로 변환한다.
- Presigned URL 생성은 같은 object key에 대한 서명 작업이며 DB 트랜잭션 안에서 원격 Storage 호출을 하지 않는다.

두 URL이 짧은 시간 동시에 유효할 수 있으므로 Frontend도 재발급 버튼을 요청 중 비활성화한다. 최종 완료에서는
실제 저장 객체를 다시 검증하므로 URL 발급만으로 작품이 활성화되지는 않는다.

#### 완료 요청

- `ACTIVE` 재요청은 동일 응답을 반환한다.
- 동시 완료 요청은 `@Version`과 상태 전이로 하나만 `ACTIVE` 전환한다.
- 중복 이미지 검사는 기존 창작자별 SHA-256 조회 정책을 유지한다.

### 5.6 오류 계약

기존 오류는 유지한다.

| 코드 | HTTP | 의미 |
|---|---:|---|
| `UPLOAD_OBJECT_NOT_FOUND` | 409 | PUT된 객체를 찾을 수 없음 |
| `UPLOAD_DECLARATION_MISMATCH` | 409 | 선언한 크기 또는 Content-Type 불일치 |
| `FILE_TOO_LARGE` | 413 | 최대 크기 초과 |
| `UNSUPPORTED_IMAGE_TYPE` | 415 | 지원하지 않는 이미지 형식 |
| `INVALID_IMAGE` | 400 | 이미지 디코딩 실패 |
| `IMAGE_TOO_SMALL` | 400 | 최소 해상도 미달 |
| `DUPLICATE_CONTENT` | 409 | 같은 창작자가 동일 이미지를 이미 등록 |

재발급용 오류를 추가한다.

| 코드 | HTTP | 의미 |
|---|---:|---|
| `UPLOAD_ALREADY_COMPLETED` | 409 | 이미 활성화된 작품의 URL 재발급 요청 |
| `UPLOAD_NOT_REFRESHABLE` | 409 | 만료 완료·철회 등 재발급할 수 없는 상태 |

기존 `UPLOAD_EXPIRED`는 호환을 위해 제거하지 않지만, 완료 API의 시간 비교에서는 더 이상 사용하지 않는다.

### 5.7 CSRF 계약

상태 변경 요청은 환경별 CSRF Cookie의 값을 `X-XSRF-TOKEN` Header에 그대로 보낸다.

```text
local: AICC_XSRF_TOKEN      -> X-XSRF-TOKEN
dev:   AICC_DEV_XSRF_TOKEN  -> X-XSRF-TOKEN
prod:  AICC_XSRF_TOKEN      -> X-XSRF-TOKEN
```

Backend Cookie 이름을 하나로 통합하지 않는다. dev와 prod가 같은 상위 Domain에서 열릴 때 Cookie 충돌을
피하기 위한 환경 분리 설정이기 때문이다.

Frontend는 배포 환경별 정확한 이름을 사용하거나 이름이 `XSRF_TOKEN`으로 끝나는 Cookie를 선택할 수 있다.
여러 후보가 동시에 존재할 가능성이 있는 환경에서는 현재 요청 대상 환경의 정확한 이름을 우선한다.

### 5.8 보상 상태 코드

`withheldReason`은 다음 값만 Frontend 계약으로 사용한다.

| 값 | 의미 |
|---|---|
| `REWARD_NOT_CONNECTED` | 블록체인 연동 비활성 |
| `WALLET_NOT_LINKED` | 사용자 지갑 미연결 |
| `REWARD_PENDING` | 제출 또는 confirmation 진행 중 |
| `DAILY_REWARD_CAP_EXCEEDED` | 일일 지급 한도 초과 |
| `REWARD_FAILED` | 영구 거절 또는 트랜잭션 실패 |
| `REWARD_STATUS_UNKNOWN` | timeout 등으로 제출 상태 불명 |
| `null` | 보상 확정 또는 보류 사유 없음 |

Backend는 이 값을 사용자용 한국어 문구로 변환하지 않는다. Frontend가 화면 맥락에 맞는 문구를 표시한다.

## 6. Style 7종 전환 설계

### 6.1 ID 보존 원칙

기존 Style ID를 새 의미로 재사용하지 않는다. 안전한 목표 매핑은 다음과 같다.

| ID | 표시명 | 정렬 | 처리 |
|---:|---|---:|---|
| 1 | 사실적 | 0 | 유지 |
| 3 | 애니 | 1 | 이름·순서 변경 |
| 2 | 일러스트 | 2 | 순서 변경 |
| 5 | 수채화 | 3 | 이름·순서 변경 |
| 4 | 3D 렌더 | 4 | 순서 변경 |
| 6 | 그래픽 | 5 | 이름·순서 변경 |
| 신규 | 픽셀아트 | 6 | 새 ID 발급 |
| 7 | 사이버·SF | 후순위 | 비활성 |
| 8 | 빈티지·레트로 | 후순위 | 비활성 |

### 6.2 사전 데이터 확인

Migration 작성 전에 각 환경에서 다음 결과를 확인한다.

```sql
SELECT t.id, t.display_name, COUNT(at.artwork_id) AS work_count
FROM tags t
LEFT JOIN artwork_tags at ON at.tag_id = t.id
WHERE t.id IN (7, 8)
GROUP BY t.id, t.display_name
ORDER BY t.id;
```

7·8번을 참조하는 작품이 있으면 자동 이동하지 않는다. 해당 작품을 어느 Style로 옮길지 또는 비활성 Style에
남길지 결정한 뒤 별도 데이터 Migration을 포함한다.

### 6.3 Flyway Migration

기존 V4를 수정하지 않고 현재 마지막 Migration 다음 번호로 새 파일을 만든다.

순서는 다음과 같다.

1. 기존 Style의 `sort_order`를 임시 범위로 이동해 unique 충돌을 방지한다.
2. 1~6번의 표시명과 최종 `sort_order`를 갱신한다.
3. 7·8번을 `active = false`로 전환하고 고유한 후순위 정렬값을 부여한다.
4. `픽셀아트`를 고정 code와 새 ID로 삽입한다.
5. `GET /api/styles` 조회에 `active = true` 조건을 추가한다.

픽셀아트 ID를 코드나 문서에 숫자로 가정하지 않는다. Frontend와 Backend 모두 API 또는 code 조회 결과를 사용한다.

### 6.4 영향

- `GET /api/styles`: 활성 7종만 반환
- 신규 작품 등록: 활성 7종만 선택 가능
- Evaluation: 활성 Style만 투표 시작 가능
- 기존 비활성 Style 작품: 데이터 정책에 따라 갤러리·평가 노출 영향 발생
- WorkRegistry·SeasonRegistry: 과거 ID 의미 보존

## 7. 구현 단위

### 커밋 1 — Prompt 가격

```text
fix: 프롬프트 가격을 문자열로 반환
```

- `PromptResponse.price`를 문자열로 변경
- API 예시와 Frontend 계약 갱신
- Artwork 모듈 컴파일

### 커밋 2 — 업로드 재시도

```text
fix: 작품 업로드 URL 재발급과 완료 재시도 지원
```

- URL 재발급 Controller/Service/Domain 추가
- 완료 API 만료 시각 거절 제거
- 재발급 오류 코드와 API 문서 추가
- 기존 local 검증 화면이 있다면 운영 `/api/**` 경로로 재발급 동작 연결
- Artwork와 app 모듈 컴파일

### 커밋 3 — 계약 문서

```text
docs: 프론트 API 보안 및 보상 계약 정리
```

- 환경별 CSRF Cookie 이름
- `withheldReason` 확정 목록
- 가격 문자열과 업로드 재발급 절차

### 커밋 4 — Style 7종

사전 데이터 정책이 확정된 경우에만 수행한다.

```text
fix: 작품 화풍 카탈로그를 확정된 7종으로 변경
```

- Flyway Migration
- 활성 Style 조회 조건
- 관련 Artwork/Evaluation 문서 갱신
- Migration 적용과 `/api/styles` 수동 확인

## 8. 검증 계획

`AGENTS.md` 지침에 따라 이번 설계만을 위한 자동 테스트를 새로 작성하지 않는다. 구현 시 각 커밋마다 최소 컴파일과
실제 운영 API 경로를 수동 확인한다.

### 8.1 Prompt 가격

1. 판매 Prompt 작품을 준비한다.
2. `GET /api/works/{workId}`를 호출한다.
3. 응답 원문에서 `price`가 따옴표가 있는 문자열인지 확인한다.
4. 공개·비공개 Prompt의 기존 노출 정책이 유지되는지 확인한다.

### 8.2 업로드 재시도

1. `POST /api/works`로 Pending 작품을 만든다.
2. 첫 URL을 사용하지 않거나 만료시킨다.
3. `POST /api/works/{workId}/upload-url`을 호출한다.
4. 응답의 `workId`와 object key가 기존 작품 기준인지 확인한다.
5. 새 URL로 PUT 후 기존 `upload-complete`를 호출한다.
6. 작품이 `ACTIVE`가 되고 새 Pending 행이 생기지 않았는지 DB에서 확인한다.
7. 같은 완료 요청을 반복해 동일 응답이 오는지 확인한다.
8. 다른 사용자와 `ACTIVE` 작품의 재발급이 거절되는지 확인한다.

### 8.3 CSRF

- local에서 `AICC_XSRF_TOKEN`으로 상태 변경 요청 성공
- dev에서 `AICC_DEV_XSRF_TOKEN`으로 상태 변경 요청 성공
- 두 환경 모두 Header는 `X-XSRF-TOKEN`

### 8.4 Style

1. Migration 전 7·8번 작품 수를 확인한다.
2. Migration을 적용한다.
3. `GET /api/styles`가 정확히 7개를 기획 순서로 반환하는지 확인한다.
4. 각 ID가 기존 의미를 유지하고 픽셀아트가 새 ID인지 확인한다.
5. 각 활성 Style로 투표 availability 조회가 가능한지 확인한다.

## 9. 운영과 후속 작업

### 9.1 관찰 항목

- URL 재발급 횟수와 실패 상태 로그
- `UPLOAD_PENDING` 행 증가량
- `UPLOAD_OBJECT_NOT_FOUND` 발생 빈도
- Style 전환 후 비활성 Style 참조 작품 수
- Frontend에서 숫자형 `prompt.price` fallback 사용 여부

### 9.2 후속 후보

| 작업 | 권장 브랜치 | 선행 조건 |
|---|---|---|
| 오래된 Pending·객체 정리 | `chore/BE/artwork-upload-cleanup` | 보존 기간과 복구 정책 |
| AI 대표 Style 분류 | `feat/BE/artwork-style-classification` | FastAPI 계약과 분석 상태 |
| 내 작품 관리 | `feat/BE/my-artworks` | 반환 상태와 분석 정보 확정 |
| 토큰 잔액 | `feat/BE/token-balance` | `CrewToken.balanceOf` RPC 설계 |
| 월별 랭킹 | `feat/BE/monthly-ranking` | Evaluation 월별 집계 규칙 |

규모가 커지면 Presigned URL 발급 기록을 별도 테이블로 남기거나 객체 업로드 이벤트를 비동기로 처리할 수 있다.
현재 규모에서는 기존 Artwork 행의 object key와 만료 시각, 낙관적 잠금을 재사용하는 편이 단순하고 유지보수하기 쉽다.

## 10. 완료 조건

- 판매 Prompt 가격이 모든 상세 응답에서 문자열이다.
- 실패한 업로드가 새 작품 생성 없이 같은 `workId`로 복구된다.
- URL 만료 후 이미 업로드된 정상 객체를 완료 처리할 수 있다.
- dev/prod CSRF 차이가 API 계약에 명시된다.
- Frontend가 사용할 `withheldReason` 목록이 실제 코드와 일치한다.
- Style 작업을 포함한다면 활성 7종만 노출되고 기존 ID 의미가 재사용되지 않는다.
- 제외 기능이 이번 브랜치에 임시 API나 임시 DB 필드로 추가되지 않는다.
